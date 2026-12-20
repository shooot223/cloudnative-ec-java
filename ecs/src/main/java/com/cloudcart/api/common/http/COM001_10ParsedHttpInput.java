package com.cloudcart.api.common.http;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 共通受付で解析した入力を保持する。<br>
 * 同名クエリは全件を残し、パス値を数値へ変換しない。
 *
 * @param <T> 専用DTO、JSONツリーまたはVoid
 * @param bodyPresent 本文が1バイト以上あったか
 * @param body 解析済み本文。未送信時はnull
 * @param query Servletでデコード済みのクエリ
 * @param pathVariables MVCで解決済みのパス変数
 */
public record COM001_10ParsedHttpInput<T>(boolean bodyPresent, T body, Map<String, List<String>> query,
        Map<String, String> pathVariables) {
    public COM001_10ParsedHttpInput {
        query = query.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey, e -> List.copyOf(e.getValue())));
        pathVariables = Map.copyOf(pathVariables);
    }

    @Override
    public String toString() {
        return "COM001_10ParsedHttpInput";
    }
}
