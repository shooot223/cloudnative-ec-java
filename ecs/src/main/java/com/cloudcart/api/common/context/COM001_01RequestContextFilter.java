package com.cloudcart.api.common.context;

import com.cloudcart.api.common.exception.COM001_08ApiExceptionHandler;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/** 要求の受付から同期処理終了まで同じ追跡IDを共有する。 */
final class COM001_01RequestContextFilter extends OncePerRequestFilter {
    private final Supplier<UUID> ids;
    private final COM001_08ApiExceptionHandler errors;
    private final COM001_09ApplicationLogWriter logs;

    COM001_01RequestContextFilter(Supplier<UUID> ids, COM001_08ApiExceptionHandler errors,
            COM001_09ApplicationLogWriter logs) {
        this.ids = ids;
        this.errors = errors;
        this.logs = logs;
    }

    /**
     * 追跡情報を設定して後続を実行し、未処理の例外だけを応答状態に応じて引き渡す。
     * @param request 受付中の要求
     * @param response 現在の応答
     * @param chain 認証以降の処理
     * @throws IOException 例外応答の書き込みにも失敗した場合
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws IOException {
        COM001_01RequestContext context = null;
        String step = "3.2";
        long start = System.nanoTime();
        boolean completed = false;
        try {
            // 外部の追跡IDには依存せず、再送時にも新しく採番する。
            context = new COM001_01RequestContext(ids.get().toString());

            // 応答で使う正本を先に保存し、同じ値を同期ログにも渡す。
            step = "3.3";
            request.setAttribute(COM001_01RequestContext.ATTRIBUTE, context);
            MDC.put(COM001_01RequestContext.MDC_KEY, context.requestId());

            // 後続が生成した正常応答・業務エラーはそのまま返す。
            step = "3.4";
            logs.request(context.requestId(), null, null, null, null);
            chain.doFilter(request, response);
            completed = true;
        } catch (Exception failure) {
            // 確定済みの応答には追記しない。例外変換中の再失敗はコンテナに伝える。
            if (response.isCommitted()) {
                logs.recordFailure(context, step, null);
            } else {
                errors.handleFilterFailure(failure, context, step, request, response);
            }
        } finally {
            try {
                if (step.equals("3.4")) {
                    var code = request.getAttribute("ec.errorCode") instanceof COM001_08ErrorCode error
                            ? error : completed ? null : COM001_08ErrorCode.INTERNAL_ERROR;
                    String function = request.getAttribute("ec.functionId") instanceof String id ? id : null;
                    logs.request(context.requestId(), function, code, response.getStatus(),
                            (System.nanoTime() - start) / 1_000_000);
                }
            } finally {
                // 終了情報を取得できない場合も追跡IDを必ず解除する。
                MDC.remove(COM001_01RequestContext.MDC_KEY);
            }
        }
    }
}
