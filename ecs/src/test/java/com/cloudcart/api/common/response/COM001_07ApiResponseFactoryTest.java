package com.cloudcart.api.common.response;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * COM001_07 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_07ApiResponseFactoryTest {
    private final COM001_07ApiResponseFactory factory = new COM001_07ApiResponseFactory();
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    @DisplayName("COM001_07_01_000 正常応答のラッパー")
    void wrapsData() {
        var result = factory.success("req-001", Map.of("id", "101"));
        assertEquals(200, result.getStatusCode().value());
        assertEquals("no-store", result.getHeaders().getCacheControl());
        assertEquals("req-001", result.getBody().requestId());
        assertEquals("101", result.getBody().data().get("id"));
        assertNull(result.getBody().error());
    }

    @Test
    @DisplayName("COM001_07_01_001 結果DTOがnull")
    void keepsNullFields() {
        var result = json.valueToTree(factory.success("req-002", null).getBody());
        assertTrue(result.get("data").isNull());
        assertTrue(result.get("error").isNull());
    }

    @Test
    @DisplayName("COM001_07_02_000 要求IDなし")
    void rejectsMissingId() {
        assertThrows(IllegalArgumentException.class, () -> factory.success("", null));
    }

    @Test
    @DisplayName("COM001_07_02_001 外部公開可能なエラーだけを返す")
    void exposesOnlyPublicDetails() {
        var fields = new ArrayList<COM001_07FieldErrorDetail>();
        var result = factory.failure("req-003", new COM001_07ApiError("FORBIDDEN", "権限がありません。", fields));
        fields.add(new COM001_07FieldErrorDetail("id", "不正です。"));
        assertEquals(200, result.getStatusCode().value());
        assertEquals("FORBIDDEN", result.getBody().error().code());
        assertNull(result.getBody().data());
        assertTrue(result.getBody().error().fieldErrors().isEmpty());
        assertEquals(3, json.valueToTree(result.getBody()).get("error").size());
    }
}
