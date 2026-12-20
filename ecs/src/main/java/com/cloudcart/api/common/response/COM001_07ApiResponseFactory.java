package com.cloudcart.api.common.response;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 共通JSONの外部公開項目を組み立てる。 */
@Component
public class COM001_07ApiResponseFactory {
    /**
     * API共通応答。
     * @param requestId 要求追跡ID
     * @param data 正常時のデータ
     * @param error エラー時の公開情報
     */
    public record COM001_07ApiResponse(String requestId, Object data, Map<String, Object> error) {}

    /**
     * 項目別の公開情報を持たない受付エラーを生成する。
     * @param requestId 追跡IDまたは採番不能を示す固定値
     * @param code 公開エラーコード
     * @param message 公開文言
     * @return データを含まないエラー応答
     */
    public COM001_07ApiResponse failure(String requestId, String code, String message) {
        return new COM001_07ApiResponse(requestId, null,
                Map.of("code", code, "message", message, "fieldErrors", List.of()));
    }
}
