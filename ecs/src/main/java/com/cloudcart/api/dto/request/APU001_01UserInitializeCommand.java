package com.cloudcart.api.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * 共通受付で確定した会員主体と解析済み入力を保持する。<br>
 * 本人識別子とトークンは認証済み主体からのみ取得する。
 *
 * @param sub 会員プールの本人識別子
 * @param accessToken 未登録時の本人属性照会用トークン
 * @param bodyPresent 本文が送信された場合はtrue
 * @param body 解析済み本文。未送信時はnull
 * @param query クエリの全項目
 */
public record APU001_01UserInitializeCommand(String sub, @JsonIgnore String accessToken,
        boolean bodyPresent, JsonNode body, Map<String, List<String>> query) {
    /** 認証情報の出力を防ぐ。<br>
     * 要求内容を文字列表現に含めない。
     *
     * @return 型名
     */
    @Override
    public String toString() {
        return "APU001_01UserInitializeCommand";
    }
}
