package com.cloudcart.api.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

/**
 * 正常・異常の共通応答を生成する。<br>
 * HTTPステータス、キャッシュ方針、null項目の出力を統一する。
 */
@Component
public final class COM001_07ApiResponseFactory {
    /**
     * 公開用の項目エラー。<br>
     * 入力値や内部クラス名は保持しない。
     *
     * @param field 公開項目パス
     * @param message 公開文言
     */
    public record COM001_07FieldErrorDetail(String field, String message) {
        public COM001_07FieldErrorDetail {
            Assert.hasText(field, "項目名が必要です");
            Assert.hasText(message, "項目文言が必要です");
        }
    }

    /**
     * 利用者向けエラー情報。<br>
     * 項目エラーの順序を維持して防御的コピーを取る。
     *
     * @param code 公開コード
     * @param message 公開文言
     * @param fieldErrors 公開する項目エラー
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record COM001_07ApiError(String code, String message, List<COM001_07FieldErrorDetail> fieldErrors) {
        public COM001_07ApiError {
            Assert.hasText(code, "コードが必要です");
            Assert.hasText(message, "文言が必要です");
            Assert.notNull(fieldErrors, "項目エラー一覧が必要です");
            Assert.noNullElements(fieldErrors, "項目エラーにnullは指定できません");
            fieldErrors = List.copyOf(fieldErrors);
        }
    }

    /**
     * 共通JSON本文。<br>
     * 結果がない場合も3項目を必ず出力する。
     *
     * @param <T> 公開結果型
     * @param requestId 追跡ID
     * @param data 正常結果
     * @param error 公開エラー
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record COM001_07ApiResponse<T>(String requestId, T data, COM001_07ApiError error) {
        public COM001_07ApiResponse {
            Assert.hasText(requestId, "追跡IDが必要です");
            Assert.isTrue(data == null || error == null, "結果とエラーは同時に指定できません");
        }
    }

    /**
     * 正常結果を包む。<br>
     * 結果がない場合もHTTP 200で返す。
     *
     * @param <T> 結果型
     * @param requestId 追跡ID
     * @param data 結果。省略時はnull
     * @return 共通正常応答
     */
    public <T> ResponseEntity<COM001_07ApiResponse<T>> success(String requestId, T data) {
        return headers().body(new COM001_07ApiResponse<>(requestId, data, null));
    }

    /**
     * エラー結果を包む。<br>
     * 異常終了時には途中のデータを含めない。
     *
     * @param requestId 追跡ID
     * @param error 利用者向けエラー
     * @return 共通エラー応答
     */
    public ResponseEntity<COM001_07ApiResponse<Void>> failure(String requestId, COM001_07ApiError error) {
        Assert.notNull(error, "エラーが必要です");
        return headers().body(new COM001_07ApiResponse<>(requestId, null, error));
    }

    private ResponseEntity.BodyBuilder headers() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore());
    }
}
