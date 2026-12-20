package com.cloudcart.api.common.http;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.MethodParameter;
import org.springframework.core.ResolvableType;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.exc.InvalidDefinitionException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/**
 * 業務APIのHTTP入力を一度だけ解析する。<br>
 * 型と構造を確認し、値の妥当性や項目間の判定はBusinessに委ねる。
 */
@Component
public final class COM001_10HttpRequestSupport implements HandlerMethodArgumentResolver {
    private final int limit;
    private final Set<String> allowed;
    private final JsonMapper json = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT, DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
            .disable(EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL,
                    EnumFeature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    COM001_10HttpRequestSupport(@Value("${app.http.max-json-body-bytes}") int limit,
            @Value("${app.http.allowed-origins}") List<String> origins) {
        if (limit < 1 || limit == Integer.MAX_VALUE || origins.isEmpty()) {
            throw new IllegalArgumentException("HTTP受付設定が不正です");
        }
        this.limit = limit;
        allowed = origins.stream().map(value -> origin(value, false)).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(COM001_10ApiInput.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
            NativeWebRequest webRequest, WebDataBinderFactory factory) throws IOException {
        var request = webRequest.getNativeRequest(HttpServletRequest.class);
        Class<?> type = ResolvableType.forMethodParameter(parameter).getGeneric(0).resolve();
        return parse(request, type);
    }

    /**
     * 本文・クエリ・パスを分けて解析する。<br>
     * 先頭から上限を1バイト超えるまでに読み取りを止める。
     *
     * @param request 受付対象の要求
     * @param type サーバー側の引数型
     * @param <T> 本文の型
     * @return 解析済み入力
     * @throws IOException 本文を読み取れない場合
     */
    @SuppressWarnings("unchecked")
    <T> COM001_10ParsedHttpInput<T> parse(HttpServletRequest request, Class<T> type) throws IOException {
        byte[] bytes = request.getInputStream().readNBytes(limit + 1);
        if (bytes.length > limit) {
            throw new COM001_08ApiException(INVALID_REQUEST, null);
        }
        T body = null;
        if (bytes.length > 0) {
            checkMediaType(request);
            if (type == Void.class) {
                throw new COM001_08ApiException(INVALID_REQUEST, null);
            }
            body = convert(bytes, type);
        } else if (type != JsonNode.class && type != Void.class) {
            throw new COM001_08ApiException(INVALID_REQUEST, null);
        }
        // クエリはServletのデコード済み配列を使い、本文の同名項目と統合しない。
        var query = new LinkedHashMap<String, List<String>>();
        request.getParameterMap().forEach((name, values) -> query.put(name, List.of(values)));
        var path = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return new COM001_10ParsedHttpInput<>(bytes.length > 0, body, query, path == null ? Map.of() : path);
    }

    /**
     * 本文のメディア型を確認する。<br>
     * JSON以外やUTF-8以外の文字コードを拒否する。
     *
     * @param request 受付中の要求
     * @throws COM001_08ApiException メディア型が不正な場合
     */
    private void checkMediaType(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Content-Type"));
        try {
            if (headers.size() == 1 && !headers.getFirst().contains(",")) {
                MediaType type = MediaType.parseMediaType(headers.getFirst());
                if (MediaType.APPLICATION_JSON.equalsTypeAndSubtype(type)
                        && (type.getCharset() == null || StandardCharsets.UTF_8.equals(type.getCharset()))) {
                    return;
                }
            }
        } catch (IllegalArgumentException e) {
            throw new COM001_08ApiException(UNSUPPORTED_MEDIA_TYPE, e);
        }
        throw new COM001_08ApiException(UNSUPPORTED_MEDIA_TYPE, null);
    }

    /**
     * 本文を指定した型へ厳密に変換する。<br>
     * 文字コード違反とDTO定義不備を区別する。
     *
     * @param <T> 受付型
     * @param bytes 本文の受信バイト列
     * @param type 対象クラス
     * @return 変換した入力
     */
    private <T> T convert(byte[] bytes, Class<T> type) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            var node = json.readTree(text);
            if (node == null || node.isMissingNode() || node.isNull() && type != JsonNode.class) {
                throw new COM001_08ApiException(INVALID_REQUEST, null);
            }
            return type == JsonNode.class ? type.cast(node) : json.treeToValue(node, type);
        } catch (InvalidDefinitionException e) {
            throw new COM001_08ApiException(INTERNAL_ERROR, e);
        } catch (CharacterCodingException | JacksonException e) {
            throw new COM001_08ApiException(INVALID_REQUEST, e);
        }
    }

    /**
     * ゲストCookieを使う更新元を照合する。<br>
     * Originが存在する場合は不正値でもRefererに切り替えない。
     *
     * @param request 更新要求
     * @throws COM001_08ApiException 送信元を許可できない場合
     */
    void checkOrigin(HttpServletRequest request) {
        boolean fallback = request.getHeader("Origin") == null;
        var values = Collections.list(request.getHeaders(fallback ? "Referer" : "Origin"));
        try {
            if (values.size() == 1 && allowed.contains(origin(values.getFirst(), fallback))) {
                return;
            }
        } catch (IllegalArgumentException e) {
            throw new COM001_08ApiException(CSRF_VALIDATION_FAILED, e);
        }
        throw new COM001_08ApiException(CSRF_VALIDATION_FAILED, null);
    }

    /**
     * 送信元の比較用表現を生成する。<br>
     * スキームとホストと実効ポートのみを比較対象にする。
     *
     * @param text 受信値または許可設定
     * @param referer Refererとしてパスを許可する場合はtrue
     * @return 比較用の送信元
     */
    private String origin(String text, boolean referer) {
        URI uri = URI.create(text);
        if (uri.getHost() == null || uri.getScheme() == null || uri.getUserInfo() != null || text.contains(",")
                || uri.getFragment() != null || uri.getPort() > 65535 || uri.getRawAuthority().endsWith(":")
                || !referer && (!uri.getRawPath().isEmpty() || uri.getRawQuery() != null)) {
            throw new IllegalArgumentException("送信元が不正です");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        int port = switch (scheme) {
            case "https" -> 443;
            case "http" -> 80;
            default -> throw new IllegalArgumentException("未対応の通信方式です");
        };
        return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + ":" + (uri.getPort() < 0 ? port : uri.getPort());
    }
}
