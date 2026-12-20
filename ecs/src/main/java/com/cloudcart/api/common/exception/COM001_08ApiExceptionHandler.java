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
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory.COM001_07ApiError;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory.COM001_07FieldErrorDetail;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.UUID;
import java.util.Comparator;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.databind.exc.InvalidDefinitionException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 受付とMVCの例外を共通応答に変換する。<br>
 * 要求ごとに一度だけ分類し、外部に公開できる情報に限定する。
 */
@RestControllerAdvice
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
     * MVCの例外を分類してJSON応答を返す。<br>
     * 業務API外の例外は標準の例外処理へ委ねる。
     *
     * @param failure MVCで捕捉した例外
     * @param request 現在の要求
     * @param response 送信状態の確認先
     * @return エラー応答。送信済みの場合はnull
     * @throws Exception 業務API以外の例外の場合
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleMvc(Exception failure, HttpServletRequest request,
            HttpServletResponse response) throws Exception {
        if (!request.getRequestURI().startsWith(request.getContextPath() + "/api/v1/")) {
            throw failure;
        }
        var context = context(request);
        if (!canWrite(failure, context, "3.4", request, response)) {
            return null;
        }
        resetBody(response);
        return convert(failure, context, null, request);
    }

    /**
     * 要求属性から追跡情報を取得する。<br>
     * 欠落時は退避用IDを一度だけ発行して保持する。
     *
     * @param request 現在の要求
     * @return 共通応答と障害記録に使う追跡情報
     */
    private COM001_01RequestContext context(HttpServletRequest request) {
        if (request.getAttribute(COM001_01RequestContext.ATTRIBUTE) instanceof COM001_01RequestContext current
                && current.requestId() != null && !current.requestId().isBlank()) {
            return current;
        }
        var replacement = new COM001_01RequestContext(UUID.randomUUID().toString());
        request.setAttribute(COM001_01RequestContext.ATTRIBUTE, replacement);
        return replacement;
    }

    /**
     * エラー応答を書き込めるか確認する。<br>
     * 確定済みの応答や処理済みの要求には追記しない。
     *
     * @param failure 発生した例外
     * @param context 追跡情報
     * @param step 発生位置
     * @param request 現在の要求
     * @param response 現在の応答
     * @return 書き込み可能な場合はtrue
     */
    private boolean canWrite(Exception failure, COM001_01RequestContext context, String step,
            HttpServletRequest request, HttpServletResponse response) {
        // 既に送信済み、切断済み、または処理中の場合は再送しない。
        if (Boolean.TRUE.equals(request.getAttribute(HANDLED))) {
            return false;
        }
        if (response.isCommitted() || failure instanceof AsyncRequestNotUsableException) {
            request.setAttribute("ec.errorCode", COM001_08ErrorCode.INTERNAL_ERROR);
            logs.recordFailure(context, step, null);
            return false;
        }
        request.setAttribute(HANDLED, true);
        return true;
    }

    /**
     * 未処理の例外を共通応答に変換する。<br>
     * 変換そのものが失敗した場合は固定文言で退避する。
     *
     * @param failure 元の例外
     * @param context 追跡情報
     * @param step フィルターの発生位置。MVC経由ならnull
     * @param request 現在の要求
     * @return 送信するエラー応答
     */
    private ResponseEntity<?> convert(Exception failure, COM001_01RequestContext context,
            String step, HttpServletRequest request) {
        String id = context == null ? "unavailable" : context.requestId();
        COM001_08ErrorCode code;
        ResponseEntity<?> result;
        try {
            Throwable cause = failure;
            for (int i = 0; i < 8 && cause instanceof ServletException && cause.getCause() != null; i++) {
                cause = cause.getCause();
            }
            code = classify(cause instanceof COM001_08RolledBackException ? cause.getCause() : cause);
            var details = code == COM001_08ErrorCode.VALIDATION_ERROR ? fields(cause)
                    : List.<COM001_07FieldErrorDetail>of();
            String message = code == COM001_08ErrorCode.SERVICE_UNAVAILABLE
                    && "APU001_01".equals(request.getAttribute("ec.functionId"))
                    ? "会員情報を取得・準備できませんでした。再試行してください。" : code.message;
            result = responses.failure(id, new COM001_07ApiError(code.name(), message, details));
        } catch (RuntimeException conversionFailure) {
            // 退避経路でFactoryを再度呼ばない。
            code = COM001_08ErrorCode.INTERNAL_ERROR;
            var body = new LinkedHashMap<String, Object>();
            body.put("requestId", id);
            body.put("data", null);
            body.put("error", java.util.Map.of("code", code.name(), "message", "処理を完了できませんでした。",
                    "fieldErrors", List.of()));
            result = ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON).body(body);
        }
        request.setAttribute("ec.errorCode", code);
        if (step == null) {
            String function = request.getAttribute("ec.functionId") instanceof String name ? name : null;
            logs.mvcFailure(id, function, code, failure, failure instanceof COM001_08RolledBackException
                    ? COM001_09ApplicationLogWriter.COM001_09DbStatus.ROLLED_BACK
                    : COM001_09ApplicationLogWriter.COM001_09DbStatus.UNKNOWN);
        } else {
            logs.recordFailure(context, step, code.name());
        }
        return result;
    }

    /**
     * 公開用の項目エラーを生成する。<br>
     * 入力値の埋め込みを避け、同じ項目と文言の組を重複させない。
     *
     * @param failure 分類済みの入力エラー
     * @return 表示順の公開項目エラー
     */
    private List<COM001_07FieldErrorDetail> fields(Throwable failure) {
        if (failure instanceof MethodArgumentNotValidException binding) {
            return binding.getFieldErrors().stream()
                    .filter(error -> publicPath(error.getField()))
                    .map(error -> new COM001_07FieldErrorDetail(error.getField(), "入力内容をご確認ください。"))
                    .distinct().sorted(order(binding.getParameter().getParameterType())).toList();
        }
        if (!(failure instanceof ConstraintViolationException invalid) || invalid.getConstraintViolations().isEmpty()) {
            return List.of();
        }
        // 公開フィールド名と定義済みの固定文言だけを利用し、違反値や例外文は使用しない。
        return invalid.getConstraintViolations().stream()
                .filter(v -> publicPath(v.getPropertyPath().toString()))
                .map(v -> new COM001_07FieldErrorDetail(v.getPropertyPath().toString(),
                        switch (v.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()) {
                            case "NotNull", "NotBlank", "NotEmpty" -> "必須項目です。";
                            case "Email" -> "メールアドレスの形式が正しくありません。";
                            default -> "入力内容をご確認ください。";
                        }))
                .distinct().sorted(order(invalid.getConstraintViolations().iterator().next().getRootBeanClass())).toList();
    }

    private boolean publicPath(String field) {
        return field.matches("[a-zA-Z][a-zA-Z0-9_]*(?:\\[[0-9]+\\])?(?:[.][a-zA-Z][a-zA-Z0-9_]*)*");
    }

    /**
     * DTOの項目順を決める。<br>
     * 同一項目の違反は公開文言順に並べる。
     *
     * @param dto リクエスト型
     * @return エラーの表示順
     */
    private Comparator<COM001_07FieldErrorDetail> order(Class<?> dto) {
        // 公開プロパティの表示順を優先し、同一項目では文言順に固定する。
        var names = java.util.Arrays.stream(dto.getDeclaredFields())
                .map(java.lang.reflect.Field::getName).toList();
        return Comparator.comparingInt((COM001_07FieldErrorDetail error) -> {
            String field = error.field().split("[.\\[]", 2)[0];
            int index = names.indexOf(field);
            return index < 0 ? Integer.MAX_VALUE : index;
        }).thenComparing(COM001_07FieldErrorDetail::field).thenComparing(COM001_07FieldErrorDetail::message);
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
        if ((context == null || context.requestId() == null || context.requestId().isBlank()) && !"3.2".equals(step)) {
            context = context(request);
        }
        if (!canWrite(failure, context, step, request, response)) {
            return;
        }
        var result = convert(failure, context, step, request);
        byte[] bytes = json.writeValueAsBytes(result.getBody());

        resetBody(response);
        response.setStatus(result.getStatusCode().value());
        result.getHeaders().forEach((name, values) -> response.setHeader(name, values.getFirst()));
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
    }

    /**
     * 未送信の本文と出力形式を初期化する。<br>
     * CORSなど本文に依存しないヘッダーは維持する。
     *
     * @param response 未確定の応答
     */
    private void resetBody(HttpServletResponse response) {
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
        if (failure instanceof ConstraintViolationException violations
                && !violations.getConstraintViolations().isEmpty()
                && violations.getConstraintViolations().stream().allMatch(v -> isRequest(v.getRootBeanClass()))) {
            return COM001_08ErrorCode.VALIDATION_ERROR;
        }
        if (failure instanceof MethodArgumentNotValidException invalid
                && isRequest(invalid.getParameter().getParameterType())) {
            return COM001_08ErrorCode.VALIDATION_ERROR;
        }
        if (failure instanceof HttpRequestMethodNotSupportedException) {
            return COM001_08ErrorCode.METHOD_NOT_ALLOWED;
        }
        if (failure instanceof HttpMediaTypeNotSupportedException) {
            return COM001_08ErrorCode.UNSUPPORTED_MEDIA_TYPE;
        }
        if (failure instanceof InvalidDefinitionException) {
            return COM001_08ErrorCode.INTERNAL_ERROR;
        }
        if (failure instanceof tools.jackson.core.exc.StreamReadException
                || failure instanceof tools.jackson.databind.exc.MismatchedInputException
                || failure instanceof HttpMessageNotReadableException
                || failure instanceof NoHandlerFoundException || failure instanceof NoResourceFoundException
                || failure instanceof MissingServletRequestParameterException || failure instanceof MethodArgumentTypeMismatchException) {
            return COM001_08ErrorCode.INVALID_REQUEST;
        }
        // PostgreSQLの接続例外（08系）と検索のキャンセル・タイムアウトを識別する。
        Throwable cause = failure;
        for (int depth = 0; depth < 8 && cause != null; depth++, cause = cause.getCause()) {
            if (cause instanceof CannotGetJdbcConnectionException || cause instanceof TransientDataAccessException
                    || cause instanceof org.springframework.transaction.TransactionTimedOutException
                    || cause instanceof SQLTimeoutException) {
                return COM001_08ErrorCode.SERVICE_UNAVAILABLE;
            }
            if (!(cause instanceof org.springframework.dao.DataAccessException
                    || cause instanceof org.apache.ibatis.exceptions.PersistenceException
                    || cause instanceof SQLException || cause.getClass() == RuntimeException.class)) {
                break;
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || java.util.Set.of("57014", "55P03", "40P01").contains(sql.getSQLState()))) {
                return COM001_08ErrorCode.SERVICE_UNAVAILABLE;
            }
        }
        return COM001_08ErrorCode.INTERNAL_ERROR;
    }

    /**
     * リクエスト用DTOの範囲を確認する。<br>
     * 内部DTOの制約違反を外部入力エラーに変換しない。
     *
     * @param type 検証対象クラス
     * @return 公開入力用パッケージの場合はtrue
     */
    private boolean isRequest(Class<?> type) {
        return type.getPackageName().equals("com.cloudcart.api.dto.request")
                || type.getPackageName().startsWith("com.cloudcart.api.dto.request.");
    }
}
