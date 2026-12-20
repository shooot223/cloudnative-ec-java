package com.cloudcart.api.controller;

import com.cloudcart.api.common.context.COM001_01RequestContext;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory.COM001_07ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;

/**
 * 業務APIの正常応答を統一する。<br>
 * 個別Controllerは業務結果を渡し、要求の追跡IDは受付時の属性から取得する。
 */
public abstract class COM001_07BaseController {
    private final COM001_07ApiResponseFactory responses;
    private final HttpServletRequest request;

    /**
     * 共通応答の生成元と現在の要求を設定する。<br>
     * Springが要求単位で解決するServletリクエストのプロキシを受け取る。
     *
     * @param responses 応答生成部品
     * @param request 現在の要求を解決するプロキシ
     */
    protected COM001_07BaseController(COM001_07ApiResponseFactory responses, HttpServletRequest request) {
        this.responses = responses;
        this.request = request;
    }

    /**
     * 業務結果を受付時の追跡IDに関連付ける。<br>
     * 会員情報や認証情報を共通応答へ追加しない。
     *
     * @param <T> 公開結果型
     * @param data 正常結果。結果がない場合はnull
     * @return HTTP 200の共通応答
     * @throws IllegalStateException 受付情報が欠落している場合
     */
    protected final <T> ResponseEntity<COM001_07ApiResponse<T>> success(T data) {
        if (!(request.getAttribute(COM001_01RequestContext.ATTRIBUTE) instanceof COM001_01RequestContext context)) {
            throw new IllegalStateException("要求コンテキストがありません");
        }
        return responses.success(context.requestId(), data);
    }
}
