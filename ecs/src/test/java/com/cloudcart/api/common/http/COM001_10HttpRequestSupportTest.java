package com.cloudcart.api.common.http;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.cloudcart.api.common.exception.COM001_08ApiException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * COM001_10 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_10HttpRequestSupportTest {
    private final COM001_10HttpRequestSupport support =
            new COM001_10HttpRequestSupport(1024, List.of("https://cloudcart-lab.click"));

    /** 数量の受付用DTO。<br>項目値の検証は行わない。
     *
     * @param quantity 数量
     */
    record COM001_10Quantity(Integer quantity) {}

    private MockHttpServletRequest input(String body) {
        var request = new MockHttpServletRequest();
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private void invalid(String body) {
        var failure = assertThrows(COM001_08ApiException.class, () -> support.parse(input(body), COM001_10Quantity.class));
        assertEquals("INVALID_REQUEST", failure.getMessage());
    }

    @Test
    @DisplayName("COM001_10_01_000 専用DTOへ変換")
    void parsesQuantity() throws IOException {
        var parsed = support.parse(input("{\"quantity\":2}"), COM001_10Quantity.class);
        assertEquals(2, parsed.body().quantity());
        assertNull(support.parse(input("{}"), COM001_10Quantity.class).body().quantity());
    }

    @Test
    @DisplayName("COM001_10_02_000 未知フィールド")
    void rejectsUnknownProperty() {
        invalid("{\"quantity\":2,\"isAdmin\":true}");
    }

    @Test
    @DisplayName("COM001_10_02_001 重複フィールド")
    void rejectsDuplicateKeys() {
        invalid("{\"quantity\":2,\"quantity\":3}");
    }

    @Test
    @DisplayName("COM001_10_02_002 Origin不一致")
    void neverFallsBackFromUntrustedOrigin() {
        var request = input("{}");
        request.addHeader("Origin", "https://other.example");
        request.addHeader("Referer", "https://cloudcart-lab.click/path");
        assertEquals("CSRF_VALIDATION_FAILED", assertThrows(COM001_08ApiException.class,
                () -> support.checkOrigin(request)).getMessage());
        request.removeHeader("Origin");
        assertDoesNotThrow(() -> support.checkOrigin(request));
    }

    @Test
    void rejectsImplicitConversionAndMalformedInput() {
        for (String body : List.of("", "null", " ", "{} {}", "{\"quantity\":\"2\"}", "{\"quantity\":true}",
                "{\"quantity\":2.5}", "{\"quantity\":2147483648}", " ".repeat(1025))) {
            invalid(body);
        }
    }

    @Test
    void distinguishesOmittedFromExplicitNull() throws IOException {
        assertFalse(support.parse(input(""), JsonNode.class).bodyPresent());
        assertTrue(support.parse(input("null"), JsonNode.class).body().isNull());
        assertThrows(COM001_08ApiException.class, () -> support.parse(input("{}"), Void.class));
    }

    @Test
    void rejectsBadEncodingAndExcessBody() {
        var malformed = input("{}");
        malformed.setContent(new byte[]{(byte) 0xc1, (byte) 0x81});
        assertEquals("INVALID_REQUEST", assertThrows(COM001_08ApiException.class,
                () -> support.parse(malformed, JsonNode.class)).getMessage());
        var wrongCharset = input("{}");
        wrongCharset.setContentType("application/json;charset=Shift_JIS");
        assertEquals("UNSUPPORTED_MEDIA_TYPE", assertThrows(COM001_08ApiException.class,
                () -> support.parse(wrongCharset, JsonNode.class)).getMessage());
        invalid(" ".repeat(1023) + "{}");
    }
}
