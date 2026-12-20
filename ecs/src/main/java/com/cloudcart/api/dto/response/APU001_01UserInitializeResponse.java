package com.cloudcart.api.dto.response;

/**
 * 初期化が完了した会員の公開情報を返す。<br>
 * 登録済み会員の取得と初回登録で同じ形式を使用する。
 *
 * @param initializationStatus 初期化状態
 * @param user 本人に公開する会員情報
 */
public record APU001_01UserInitializeResponse(String initializationStatus, APU001_01User user) {
    /**
     * 本人に表示する登録情報を保持する。<br>
     * Cognitoの識別子と内部状態は公開しない。
     *
     * @param userId 会員IDの10進文字列
     * @param name 登録氏名
     * @param email 登録メールアドレス
     */
    public record APU001_01User(String userId, String name, String email) {}
}
