package com.cloudcart.api.common.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;

/**
 * 認証に使用するヘッダーの受信値を保持する。<br>
 * 重複を検出できるよう、結合や正規化を行わず各値を渡す。
 *
 * @param authorizationValues Bearer認証ヘッダー
 * @param subValues 本人識別子
 * @param issuerValues 発行元
 * @param clientIdValues クライアントID
 * @param tokenUseValues トークン用途
 */
public record COM001_02AuthHeaderInput(@JsonIgnore List<String> authorizationValues,
        List<String> subValues, List<String> issuerValues, List<String> clientIdValues,
        List<String> tokenUseValues) {
    /**
     * 認証用の5種類のヘッダーを収集する。<br>
     * Servletのヘッダー名照合を利用し、本文やCookieは読み取らない。
     *
     * @param request 受付済みのHTTP要求
     * @return ヘッダーごとの全受信値
     */
    static COM001_02AuthHeaderInput from(HttpServletRequest request) {
        return new COM001_02AuthHeaderInput(
                Collections.list(request.getHeaders("Authorization")),
                Collections.list(request.getHeaders("X-EC-Verified-Sub")),
                Collections.list(request.getHeaders("X-EC-Verified-Issuer")),
                Collections.list(request.getHeaders("X-EC-Verified-Client-Id")),
                Collections.list(request.getHeaders("X-EC-Verified-Token-Use")));
    }

    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "COM001_02AuthHeaderInput";
    }
}
