package com.cloudcart.api.common.cursor;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.DateTimeException;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 一覧の継続位置を署名付きカーソルに変換する。<br>
 * 検索条件・主体・初回期限を固定し、署名を確認してから境界キーを読み取る。
 */
@Component
public final class COM001_12CursorCodec {
    /** 初回取得からの有効期間（秒）。<br>
     * 次ページでも同じ期限を使用する。
     */
    private static final long LIFETIME = 1800;
    /**
     * カーソル外部形式の符号化器。<br>
     * 署名と本文をパディングなしのBase64urlに変換する。
     */
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    /**
     * 署名済み本文専用のJSON変換器。<br>
     * 重複キーと不要なネスト、末尾の別データを拒否する。
     */
    private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(2).build()).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    /**
     * 境界時刻の書式。<br>
     * DBのミリ秒精度を維持しUTCで出力する。
     */
    private static final java.time.format.DateTimeFormatter UTC =
            new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private final SecretKeySpec secret;
    private final Clock clock;

    @Autowired
    COM001_12CursorCodec(@Value("${app.cursor.signing-key}") String encoded) {
        this(Base64.getDecoder().decode(encoded), Clock.systemUTC());
    }

    COM001_12CursorCodec(byte[] key, Clock clock) {
        if (key.length < 32) {
            throw new IllegalArgumentException("署名鍵には32バイト以上が必要です");
        }
        secret = new SecretKeySpec(key, "HmacSHA256");
        this.clock = clock;
    }

    /**
     * サーバーで決定した検索条件。<br>
     * 正規化済みの条件を保持し、検索語や主体を文字列表示しない。
     *
     * @param scope 一覧機能ID
     * @param conditions 検証済み条件
     * @param actorType 主体区分。商品一覧はnull
     * @param actorId 認証後のDB識別子。商品一覧はnull
     */
    public record COM001_12CursorContext(String scope, Map<String, String> conditions, String actorType, Long actorId) {
        public COM001_12CursorContext {
            if (scope == null || conditions == null || conditions.values().stream().anyMatch(java.util.Objects::isNull)
                    || conditions.keySet().stream().anyMatch(java.util.Objects::isNull)) {
                throw internal();
            }
            conditions = Map.copyOf(conditions);
            boolean valid = switch (scope) {
                case "APU002_01", "APA002_01" -> conditions.keySet().equals(Set.of("keyword"))
                        && actorType == null && actorId == null;
                case "APU005_01" -> conditions.isEmpty() && "USER".equals(actorType);
                case "APA003_01" -> conditions.keySet().equals(Set.of("keyword", "status")) && "ADMIN".equals(actorType);
                case "APU006_02" -> conditions.equals(Map.of("status", "PROCESSING"))
                        && ("USER".equals(actorType) || "GUEST".equals(actorType));
                case "APA004_01" -> conditions.equals(Map.of("status", "PROCESSING")) && "ADMIN".equals(actorType);
                default -> false;
            };
            if (!valid || actorType != null && (actorId == null || actorId < 1)) {
                throw internal();
            }
        }

        @Override
        public String toString() {
            return scope;
        }
    }

    /**
     * 降順検索の境界。<br>
     * 商品はID、注文は確定日時とID、未解決操作は作成日時と操作識別子を使う。
     *
     * @param id 商品または注文ID
     * @param time 確定日時または作成日時（ミリ秒精度）
     * @param sourceRank 管理者操作の区分
     * @param operationId 操作UUID
     */
    public record COM001_12CursorKey(Long id, Instant time, Integer sourceRank, UUID operationId) {}

    /**
     * 署名と条件を確認した継続位置。<br>
     * 外部入力から直接構築できないよう、生成をデコード処理に限定する。
     */
    public static final class COM001_12VerifiedCursor {
        private final COM001_12CursorKey key;
        private final COM001_12CursorContext context;
        private final long exp;

        private COM001_12VerifiedCursor(COM001_12CursorKey key, COM001_12CursorContext context, long exp) {
            this.key = key;
            this.context = context;
            this.exp = exp;
        }

        /** 検証済みの境界を返す。<br>
         * 次の検索の条件に使用する。
         *
         * @return 継続キー
         */
        public COM001_12CursorKey key() {
            return key;
        }
    }

    /**
     * 返却した最後の行から次ページのカーソルを生成する。<br>
     * 追加取得では受信済みの有効期限を延長しない。
     *
     * @param key 最終返却行の境界
     * @param context サーバー側で確定した検索条件
     * @param previous 同じ検索で検証済みのカーソル
     * @return 署名付きの継続位置
     * @throws COM001_08ApiException 内部引数不正または期限切れの場合
     */
    public String encode(COM001_12CursorKey key, COM001_12CursorContext context,
            Optional<COM001_12VerifiedCursor> previous) {
        if (context == null || key == null || previous == null || !validKey(context.scope(), key)
                || previous.isPresent() && !previous.get().context.equals(context)) {
            throw internal();
        }
        long exp = previous.map(v -> v.exp).orElseGet(() -> Math.addExact(clock.instant().getEpochSecond(), LIFETIME));
        checkTime(exp);
        String payload = ENCODER.encodeToString(JSON.writeValueAsBytes(payload(context, key, exp)));
        String token = payload + "." + ENCODER.encodeToString(mac(payload));
        if (token.length() > 2048) {
            throw internal();
        }
        checkTime(exp);
        return token;
    }

    /**
     * 受信カーソルの署名・境界・用途・期限を確認する。<br>
     * JSON解析前に長さと符号化を確認し、受信した文字列に対して署名を検証する。
     *
     * @param cursor 受信値。未指定はnull
     * @param context 現在の検索条件
     * @return 検証済みの継続位置。未指定の場合のみ空
     * @throws COM001_08ApiException 条件不一致、形式不正または期限切れの場合
     */
    public Optional<COM001_12VerifiedCursor> decode(String cursor, COM001_12CursorContext context) {
        if (context == null) {
            throw internal();
        }
        if (cursor == null) {
            return Optional.empty();
        }
        if (cursor.length() > 2048 || !cursor.matches("[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")) {
            throw invalid();
        }
        try {
            int dot = cursor.indexOf('.');
            String text = cursor.substring(0, dot);
            byte[] bytes = canonicalBytes(text);
            byte[] signature = canonicalBytes(cursor.substring(dot + 1));
            if (signature.length != 32 || !MessageDigest.isEqual(mac(text), signature)) {
                throw invalid();
            }

            // 境界値から期待する全フィールドを再構成し、余分な項目や型の違いも拒否する。
            var node = JSON.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
            if (!node.isObject() || !node.path("exp").isIntegralNumber() || !node.path("exp").canConvertToLong()) {
                throw invalid();
            }
            long exp = node.get("exp").longValue();
            var key = readKey(context.scope(), node);
            if (!validKey(context.scope(), key)
                    || !node.equals(JSON.readTree(JSON.writeValueAsBytes(payload(context, key, exp))))) {
                throw invalid();
            }
            checkTime(exp);
            return Optional.of(new COM001_12VerifiedCursor(key, context, exp));
        } catch (IllegalArgumentException | DateTimeException | CharacterCodingException | JacksonException e) {
            throw new COM001_08ApiException(CURSOR_INVALID, e);
        }
    }

    /**
     * 応答直前に期限を再確認する。<br>
     * 最終ページでも検索中に期限が切れた場合は再取得を求める。
     *
     * @param cursor 検証済みカーソル
     * @throws COM001_08ApiException 有効期間外の場合
     */
    public void assertNotExpired(COM001_12VerifiedCursor cursor) {
        if (cursor == null) {
            throw internal();
        }
        checkTime(cursor.exp);
    }

    /**
     * カーソルの残存期間を確認する。<br>
     * 初回発行時の上限を超える未来の期限も拒否する。
     *
     * @param exp 期限のUTC Unix秒
     * @throws COM001_08ApiException 期限外の場合
     */
    private void checkTime(long exp) {
        long now = clock.instant().getEpochSecond();
        if (exp <= 0 || exp <= now || exp > Math.addExact(now, LIFETIME)) {
            throw invalid();
        }
    }

    /**
     * Base64urlの標準表現を確認する。<br>
     * 復号後の再符号化で別表記になる値を拒否する。
     *
     * @param text 受信した符号化文字列
     * @return 復号結果
     */
    private byte[] canonicalBytes(String text) {
        byte[] bytes = Base64.getUrlDecoder().decode(text);
        if (!ENCODER.encodeToString(bytes).equals(text)) {
            throw invalid();
        }
        return bytes;
    }

    /**
     * 用途に対応する境界項目を読み取る。<br>
     * 署名確認後にだけ実行し、形式の厳密な照合は呼び出し側で行う。
     *
     * @param scope 一覧の機能ID
     * @param node 署名済み本文
     * @return 用途別の継続キー
     */
    private COM001_12CursorKey readKey(String scope, JsonNode node) {
        return switch (scope) {
            case "APU002_01", "APA002_01" -> new COM001_12CursorKey(Long.valueOf(node.path("lastId").asString()),
                    null, null, null);
            case "APU005_01", "APA003_01" -> new COM001_12CursorKey(Long.valueOf(node.path("lastId").asString()),
                    Instant.parse(node.path("lastConfirmedAt").asString()), null, null);
            default -> new COM001_12CursorKey(null, Instant.parse(node.path("lastCreatedAt").asString()),
                    scope.equals("APA004_01") ? node.path("lastSourceRank").asInt(-1) : null,
                    UUID.fromString(node.path("lastOperationId").asString()));
        };
    }

    /**
     * 継続キーと一覧種別を照合する。<br>
     * 日時精度、識別子、操作元の区分を確認する。
     *
     * @param scope 一覧の機能ID
     * @param key 境界値
     * @return 設計された組み合わせの場合はtrue
     */
    private boolean validKey(String scope, COM001_12CursorKey key) {
        if (key.time != null && (key.time.getNano() % 1_000_000 != 0
                || !UTC.format(key.time).matches("[0-9]{4}-.+"))) {
            return false;
        }
        boolean id = key.id != null && key.id > 0 && key.operationId == null && key.sourceRank == null;
        boolean operation = key.id == null && key.time != null && key.operationId != null
                && key.operationId.version() == 4 && key.operationId.variant() == 2;
        return switch (scope) {
            case "APU002_01", "APA002_01" -> id && key.time == null;
            case "APU005_01", "APA003_01" -> id && key.time != null;
            case "APU006_02" -> operation && key.sourceRank == null;
            case "APA004_01" -> operation && key.sourceRank != null && (key.sourceRank == 0 || key.sourceRank == 1);
            default -> false;
        };
    }

    /**
     * 署名対象の項目を定義順で組み立てる。<br>
     * 条件と主体は原文を含めずハッシュ値を使用する。
     *
     * @param ctx 検索条件と主体
     * @param key 境界値
     * @param exp 期限のUTC Unix秒
     * @return 署名対象の項目
     */
    private Map<String, Object> payload(COM001_12CursorContext ctx, COM001_12CursorKey key, long exp) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("v", 1);
        fields.put("scope", ctx.scope);
        if (key.id != null) {
            fields.put("lastId", key.id.toString());
            if (key.time != null) {
                fields.put("lastConfirmedAt", UTC.format(key.time));
            }
        } else {
            fields.put("lastCreatedAt", UTC.format(key.time));
            if (key.sourceRank != null) {
                fields.put("lastSourceRank", key.sourceRank);
            }
            fields.put("lastOperationId", key.operationId.toString());
        }
        // 商品は既存形式のSHA-256、他の一覧は用途別のHMACで照合する。
        var hex = HexFormat.of();
        if (ctx.actorType == null) {
            try {
                var digest = MessageDigest.getInstance("SHA-256");
                fields.put("queryHash", hex.formatHex(digest.digest(ctx.conditions.get("keyword").getBytes(StandardCharsets.UTF_8))));
            } catch (GeneralSecurityException e) {
                throw new COM001_08ApiException(INTERNAL_ERROR, e);
            }
        } else {
            String sorted = new TreeMap<>(ctx.conditions).entrySet().stream()
                    .map(e -> quote(e.getKey()) + ":" + quote(e.getValue())).collect(Collectors.joining(",", "{", "}"));
            fields.put("queryHash", hex.formatHex(mac("query\0" + ctx.scope + "\0" + sorted)));
            fields.put("actorHash", hex.formatHex(mac("actor\0" + ctx.scope + "\0" + ctx.actorType + "\0" + ctx.actorId)));
        }
        fields.put("exp", exp);
        return fields;
    }

    /**
     * 条件ハッシュ用のJSON文字列を生成する。<br>
     * 制御文字を小文字16進数で明示し、Unicodeを正規化しない。
     *
     * @param text 条件名または条件値
     * @return 引用符を含むJSON文字列
     */
    private String quote(String text) {
        var result = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c < 32) {
                result.append("\\u00").append(HexFormat.of().toHexDigits((byte) c));
            } else {
                if (c == '"' || c == '\\') {
                    result.append('\\');
                }
                result.append(c);
            }
        }
        return result.append('"').toString();
    }

    /**
     * 署名鍵でHMAC-SHA256を計算する。<br>
     * 呼び出しごとに独立したMacを生成する。
     *
     * @param text 対象文字列
     * @return 32バイトの認証値
     */
    private byte[] mac(String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secret);
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new COM001_08ApiException(INTERNAL_ERROR, e);
        }
    }

    private static COM001_08ApiException internal() {
        return new COM001_08ApiException(INTERNAL_ERROR, null);
    }

    private static COM001_08ApiException invalid() {
        return new COM001_08ApiException(CURSOR_INVALID, null);
    }
}
