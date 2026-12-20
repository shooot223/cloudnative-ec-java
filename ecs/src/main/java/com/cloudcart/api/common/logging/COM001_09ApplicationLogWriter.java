package com.cloudcart.api.common.logging;

import com.cloudcart.api.common.context.COM001_01RequestContext;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 業務イベントを1行のJSONで記録する。<br>
 * 許可された項目だけを転記し、ログ障害を業務へ伝播させない。
 */
@Component
public class COM001_09ApplicationLogWriter {
    private static final Logger LOG = LoggerFactory.getLogger("com.cloudcart.api.ApiLog");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AtomicLong NEXT_WARNING = new AtomicLong();
    private static final AtomicLong FAILURES = new AtomicLong();
    private final BiConsumer<Level, String> output;
    private final String service;
    private final String environment;
    private final long warningInterval;

    /** サーバーで定義したイベント区分。<br>受付と業務処理の記録を区別する。 */
    public enum COM001_09EventType { REQUEST_START, REQUEST_END, PROCESS, ERROR }
    /** 業務上の結果。<br>HTTPステータスとは独立して指定する。 */
    public enum COM001_09Outcome { IN_PROGRESS, SUCCESS, BUSINESS_ERROR, SYSTEM_ERROR, UNKNOWN }
    /** 確認できたDB状態。<br>コミット未確認の場合は確定扱いにしない。 */
    public enum COM001_09DbStatus { NOT_APPLICABLE, READ_ONLY, IN_PROGRESS, COMMITTED, ROLLED_BACK, UNKNOWN }

    /**
     * サーバー内部で組み立てるログイベント。<br>
     * 原因例外は型と位置だけを参照し、内容は出力しない。
     *
     * @param type イベント種別
     * @param functionId サーバーで決定した機能ID
     * @param step 処理番号
     * @param requestId 内部追跡ID
     * @param outcome 業務結果
     * @param errorCode 公開コード
     * @param dbStatus 確認済みDB状態
     * @param identifiers 検証済みの追跡項目
     * @param durationMs 経過時間（ミリ秒）
     * @param httpStatus 実際のHTTPステータス
     * @param cause 障害の原因
     */
    public record COM001_09Event(COM001_09EventType type, String functionId, String step, String requestId,
            COM001_09Outcome outcome, COM001_08ErrorCode errorCode, COM001_09DbStatus dbStatus,
            Map<String, String> identifiers, Long durationMs, Integer httpStatus, Throwable cause) {
        public COM001_09Event {
            identifiers = identifiers == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(identifiers));
        }

        @Override
        public String toString() {
            return "COM001_09Event";
        }
    }

    @Autowired
    COM001_09ApplicationLogWriter(@Value("${spring.application.name}") String service,
            @Value("${app.environment:unknown}") String environment,
            @Value("${app.log.warning-interval-ms:60000}") long interval) {
        this(service, environment, interval, (level, line) -> LOG.atLevel(level).log(line));
    }

    COM001_09ApplicationLogWriter(String service, String environment, long interval, BiConsumer<Level, String> output) {
        this.output = output;
        this.service = service;
        this.environment = environment;
        this.warningInterval = interval;
    }

    /**
     * 受付時のエラーを一度記録する。<br>
     * 分類できない障害はシステムエラーとして記録する。
     *
     * @param context 追跡情報。採番前ならnull
     * @param step 発生位置
     * @param code エラーコード。未分類の場合はnull
     */
    public void recordFailure(COM001_01RequestContext context, String step, String code) {
        COM001_08ErrorCode error = null;
        if (code != null) {
            try {
                error = COM001_08ErrorCode.valueOf(code);
            } catch (IllegalArgumentException ignored) {
                error = COM001_08ErrorCode.INTERNAL_ERROR;
            }
        }
        write(new COM001_09Event(COM001_09EventType.ERROR, "COM001_01", step,
                context == null ? "unavailable" : context.requestId(), outcome(error), error,
                null, null, null, null, null));
    }

    /**
     * 同期要求の開始と終了を記録する。<br>
     * 例外応答がHTTP 200でも業務上の成功として扱わない。
     *
     * @param id 採番された追跡ID
     * @param functionId 個別APIの機能ID。未解決時はnull
     * @param code 例外処理が確定したエラーコード
     * @param status 終了時のHTTPステータス。開始時はnull
     * @param elapsed 経過時間（ミリ秒）
     */
    public void request(String id, String functionId, COM001_08ErrorCode code, Integer status, Long elapsed) {
        boolean start = status == null;
        var result = start ? COM001_09Outcome.IN_PROGRESS : code == null ? COM001_09Outcome.SUCCESS : outcome(code);
        write(new COM001_09Event(start ? COM001_09EventType.REQUEST_START : COM001_09EventType.REQUEST_END,
                functionId, null, id, result, code, null, null, elapsed, status, null));
    }

    /**
     * MVCで分類された障害を記録する。<br>
     * 個別APIの機能IDが取得できない場合も、受付フィルターの障害として記録しない。
     *
     * @param id 要求の追跡ID
     * @param functionId 機能ID。未解決時はnull
     * @param code 分類結果
     * @param cause 例外型と処理位置の取得元
     * @param dbStatus 確認済みのDB確定状況
     */
    public void mvcFailure(String id, String functionId, COM001_08ErrorCode code, Throwable cause,
            COM001_09DbStatus dbStatus) {
        write(new COM001_09Event(COM001_09EventType.ERROR, functionId, null, id,
                outcome(code), code, dbStatus, null, null, null, cause));
    }

    /**
     * エラー分類からログ上の結果を判定する。<br>
     * DBと外部連携の障害を業務上の拒否と区別する。
     *
     * @param code 公開エラーコード
     * @return 記録する結果
     */
    private COM001_09Outcome outcome(COM001_08ErrorCode code) {
        return switch (code) {
            case null -> COM001_09Outcome.SYSTEM_ERROR;
            case INTERNAL_ERROR, SERVICE_UNAVAILABLE, COGNITO_UNAVAILABLE -> COM001_09Outcome.SYSTEM_ERROR;
            default -> COM001_09Outcome.BUSINESS_ERROR;
        };
    }

    /**
     * 許可項目だけでイベントを出力する。<br>
     * 出力失敗時はカウンターを増やし、固定の診断を一定間隔でだけ出力する。
     *
     * @param event サーバーで作成したイベント
     */
    public void write(COM001_09Event event) {
        try {
            var outcome = event.type == COM001_09EventType.REQUEST_START ? COM001_09Outcome.IN_PROGRESS
                    : event.outcome == null ? COM001_09Outcome.UNKNOWN : event.outcome;
            Level level = switch (event.type) {
                case REQUEST_START, REQUEST_END -> Level.INFO;
                case PROCESS, ERROR -> switch (outcome) {
                    case BUSINESS_ERROR -> Level.WARN;
                    case SYSTEM_ERROR -> Level.ERROR;
                    default -> event.type == COM001_09EventType.ERROR ? Level.ERROR : Level.INFO;
                };
            };
            var fields = new LinkedHashMap<String, Object>();
            fields.put("timestamp", Instant.now().toString());
            fields.put("level", level);
            fields.put("eventType", event.type);
            fields.put("service", service);
            fields.put("environment", environment);
            fields.put("functionId", event.functionId != null && event.functionId.matches("(APU|APA|COM|BAT)[0-9]{3}_[0-9]{2}")
                    ? event.functionId : "UNKNOWN");
            fields.put("outcome", outcome);
            fields.put("dbStatus", event.dbStatus == null ? COM001_09DbStatus.UNKNOWN : event.dbStatus);
            if (event.errorCode != null) {
                fields.put("errorCode", event.errorCode);
            }
            if (event.durationMs != null && event.durationMs >= 0) {
                fields.put("durationMs", event.durationMs);
            }
            if (event.httpStatus != null && event.httpStatus >= 100 && event.httpStatus <= 599) {
                fields.put("httpStatus", event.httpStatus);
            }
            // 許可した識別子だけを個別に取り出し、MDC全体や例外文を出力しない。
            String mdcId = MDC.get("requestId");
            String id = event.requestId == null ? mdcId : event.requestId;
            if (mdcId != null && event.requestId != null && !mdcId.equals(event.requestId)) {
                fields.put("contextMismatch", true);
            }
            put(fields, "requestId", id, "unavailable|req-[A-Za-z0-9-]{1,60}|[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");
            if (!fields.containsKey("requestId")) {
                fields.put("requestId", null);
                fields.put("contextMissing", true);
            }
            put(fields, "step", event.step, "[0-9]{1,3}([.][0-9]{1,3}){1,3}");
            for (String key : Set.of("operationId", "eventId", "snsMessageId", "sqsMessageId")) {
                put(fields, key, event.identifiers.get(key), "[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
            }
            put(fields, "orderId", event.identifiers.get("orderId"), "[1-9][0-9]{0,18}");
            put(fields, "sesMessageId", event.identifiers.get("sesMessageId"), "[a-zA-Z0-9-]{1,128}");
            put(fields, "transactionName", event.identifiers.get("transactionName"), "USER_INITIALIZE|ORDER_CREATE");
            put(fields, "reasonCode", event.identifiers.get("reasonCode"), "INVALID_IMAGE_KEY|SEND_FAILED|TIMEOUT");
            if (event.cause != null) {
                addCause(fields, event.cause);
            }
            fields.put("message", switch (event.type) {
                case REQUEST_START -> "受付を開始しました。";
                case REQUEST_END -> "受付を終了しました。";
                case ERROR -> "処理中にエラーが発生しました。";
                case PROCESS -> "処理状況を記録しました。";
            });
            output.accept(level, JSON.writeValueAsString(fields));
        } catch (RuntimeException failure) {
            FAILURES.incrementAndGet();
            long now = System.currentTimeMillis();
            long next = NEXT_WARNING.get();
            if (now >= next && NEXT_WARNING.compareAndSet(next, now + warningInterval)) {
                try {
                    System.err.println("APPLICATION_LOG_WRITE_FAILED");
                } catch (RuntimeException ignored) {
                    // 退避先の障害でも再送しない。
                }
            }
        }
    }

    private void put(Map<String, Object> fields, String key, String value, String rule) {
        if (value != null && value.matches(rule)) {
            fields.put(key, value);
        }
    }

    /**
     * 例外型と発生位置だけを抽出する。<br>
     * 原因の循環と過剰なスタック出力を防ぐ。
     *
     * @param fields ログ項目の格納先
     * @param cause 発生した例外
     */
    private void addCause(Map<String, Object> fields, Throwable cause) {
        var types = new ArrayList<String>();
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var t = cause; t != null && types.size() < 3 && visited.add(t); t = t.getCause()) {
            types.add(t.getClass().getName());
        }
        fields.put("exceptionClass", types.getFirst());
        fields.put("causeClasses", types.subList(1, types.size()));
        fields.put("stackFrames", java.util.Arrays.stream(cause.getStackTrace()).limit(20)
                .map(frame -> frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber()).toList());
    }
}
