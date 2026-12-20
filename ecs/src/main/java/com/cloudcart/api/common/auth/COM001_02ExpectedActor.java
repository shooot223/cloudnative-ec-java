package com.cloudcart.api.common.auth;

/**
 * 認証必須ルートの対象領域を表す。<br>
 * 管理者領域の本人判定後も、業務権限は後続処理で確認する。
 */
public enum COM001_02ExpectedActor {
    USER, ADMIN
}
