package com.cloudcart.api.common.exception;

import com.cloudcart.api.common.context.COM001_01RequestContext;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** MVCに届かない受付フィルターの例外を共通エラー応答に変換する。 */
@Component
public class COM001_08ApiExceptionHandler {
    /** 同じ要求でエラー応答の書き込みを繰り返さないための属性。 */
    private static final String HANDLED = "ec.errorHandled";
    private final COM001_07ApiResponseFactory responses;
    private final COM001_09ApplicationLogWriter logs;
    private final JsonMapper json;

    /**
     * 例外応答に使用する共通部品を設定する。
     * @param responses 共通応答の生成元
     * @param logs 秘匿済みの障害記録先
     * @param json 応答のJSON変換器
     */
    public COM001_08ApiExceptionHandler(COM001_07ApiResponseFactory responses,
            COM001_09ApplicationLogWriter logs, JsonMapper json) {
        this.responses = responses;
        this.logs = logs;
        this.json = json;
    }

    /**
     * 確定前の本文を破棄し、受付時に確保できたIDでエラーを一度だけ返す。
     * @param failure 未処理の例外
     * @param context 採番済みの要求情報。生成失敗時はnull
     * @param step 受付の処理番号
     * @param request 処理中の要求
     * @param response エラーの出力先
     * @throws IOException エラー本文を送信できない場合
     */
    public void handleFilterFailure(Exception failure, COM001_01RequestContext context, String step,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (response.isCommitted() || Boolean.TRUE.equals(request.getAttribute(HANDLED))) {
            logs.recordFailure(context, step, null);
            return;
        }
        request.setAttribute(HANDLED, true);

        // 採番失敗時は生成を繰り返さず、下流で分類済みのエラーだけを引き継ぐ。
        Throwable cause = failure;
        while (cause instanceof ServletException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        var code = classify(cause);
        logs.recordFailure(context, step, code.name());
        String id = context == null ? "unavailable" : context.requestId();
        var body = responses.failure(id, code.name(), code.message);
        byte[] bytes = json.writeValueAsBytes(body);

        // Writerの文字コードも初期化し、元の本文に依存しないヘッダーを戻す。
        var headers = new LinkedHashMap<String, Collection<String>>();
        for (String name : response.getHeaderNames()) {
            switch (name.toLowerCase(Locale.ROOT)) {
                case "content-type", "content-length", "content-encoding", "content-range",
                        "transfer-encoding", "etag", "last-modified", "cache-control" -> {}
                default -> headers.put(name, java.util.List.copyOf(response.getHeaders(name)));
            }
        }
        response.reset();
        headers.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Cache-Control", "no-store");
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
    }

    /**
     * 分類済みの例外と一時的なDB障害を判別する。<br>
     * 検索タイムアウトや接続障害がラップされている場合は原因例外も確認する。
     *
     * @param failure Servletのラッパーを除いた例外
     * @return 利用者に返すエラー分類
     */
    private COM001_08ErrorCode classify(Throwable failure) {
        if (failure instanceof COM001_08ApiException api) {
            return api.code;
        }
        // PostgreSQLの接続例外（08系）と検索のキャンセル・タイムアウトを識別する。
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotGetJdbcConnectionException || cause instanceof TransientDataAccessException
                    || cause instanceof SQLTimeoutException) {
                return COM001_08ErrorCode.SERVICE_UNAVAILABLE;
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || "57014".equals(sql.getSQLState()))) {
                return COM001_08ErrorCode.SERVICE_UNAVAILABLE;
            }
        }
        return COM001_08ErrorCode.INTERNAL_ERROR;
    }
}
