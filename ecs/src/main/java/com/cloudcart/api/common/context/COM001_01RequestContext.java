package com.cloudcart.api.common.context;

/**
 * 同期リクエスト内で共有する変更不可の追跡情報。
 * @param requestId ECSで発行した要求単位のUUID
 */
public record COM001_01RequestContext(String requestId) {
    /** 共通応答と例外処理が参照するServlet要求属性のキー。 */
    public static final String ATTRIBUTE = "ec.requestContext";

    /** 同期処理のログに追跡IDを付与するMDCキー。 */
    public static final String MDC_KEY = "requestId";
}
