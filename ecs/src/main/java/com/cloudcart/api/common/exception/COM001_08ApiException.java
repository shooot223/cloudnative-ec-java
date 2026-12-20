package com.cloudcart.api.common.exception;

/** 後続処理が判定した公開可能なエラー分類を保持する。 */
public final class COM001_08ApiException extends RuntimeException {
    /** 受付経路で利用する公開エラーコードと固定文言。 */
    public enum COM001_08ErrorCode {
        INVALID_REQUEST("リクエストの内容が正しくありません。"),
        UNAUTHENTICATED("ログイン状態を確認できませんでした。再度ログインしてください。"),
        FORBIDDEN("この操作を実行する権限がありません。"),
        CSRF_VALIDATION_FAILED("操作を確認できませんでした。画面を再読み込みしてください。"),
        METHOD_NOT_ALLOWED("この操作は指定された方法では実行できません。"),
        UNSUPPORTED_MEDIA_TYPE("リクエストの形式が正しくありません。"),
        SERVICE_UNAVAILABLE("処理を完了できませんでした。時間をおいて再試行してください。"),
        INTERNAL_ERROR("処理を完了できませんでした。");

        final String message;

        COM001_08ErrorCode(String message) {
            this.message = message;
        }
    }

    final COM001_08ErrorCode code;

    /**
     * 原因例外を保持し、公開文言は固定の分類から決定する。
     * @param code 公開エラー分類
     * @param cause 元の例外。業務判定による拒否の場合はnull
     */
    public COM001_08ApiException(COM001_08ErrorCode code, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
    }
}
