package com.cloudcart.api.common.exception;

/**
 * ロールバック完了を共通例外処理に伝える。<br>
 * 例外の分類には元の原因を使い、確定状況を例外の種類から推測しない。
 */
public final class COM001_08RolledBackException extends RuntimeException {
    /**
     * 取り消しの確認後に元の例外を保持する。<br>
     * 確定状況が不明な場合には使用しない。
     *
     * @param cause 分類対象の例外
     */
    public COM001_08RolledBackException(RuntimeException cause) {
        super("ロールバック確認済み", cause);
    }
}
