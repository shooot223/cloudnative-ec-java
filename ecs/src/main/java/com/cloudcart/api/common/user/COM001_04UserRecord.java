package com.cloudcart.api.common.user;

/**
 * 会員検索で取得した5項目を保持する。<br>
 * 会員状態は利用可否を判定せず、DBの値を呼び出し元へ渡す。
 *
 * @param id 会員ID
 * @param cognitoSub 会員プールの本人識別子
 * @param name 登録氏名
 * @param email 登録メールアドレス
 * @param status 会員状態
 */
public record COM001_04UserRecord(Long id, String cognitoSub, String name, String email, String status) {
    /**
     * 会員情報を含まない型名を返す。<br>
     * デバッグ出力に氏名やメールアドレスが混入するのを防ぐ。
     *
     * @return 型名
     */
    @Override
    public String toString() {
        return "COM001_04UserRecord";
    }
}
