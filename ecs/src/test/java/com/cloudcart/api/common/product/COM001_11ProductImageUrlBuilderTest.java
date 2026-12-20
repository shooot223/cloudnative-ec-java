package com.cloudcart.api.common.product;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.util.List;

/**
 * COM001_11 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_11ProductImageUrlBuilderTest {
    private final String origin = "https://images.example.com/";
    private final COM001_11ProductImageUrlBuilder builder = new COM001_11ProductImageUrlBuilder(origin);

    @Test
    @DisplayName("COM001_11_01_000 配信URL生成")
    void encodesRawKey() {
        assertEquals(origin + "product-images/a%20b.png", builder.build("product-images/a b.png"));
        assertEquals(origin + "product-images/%E7%94%BB%2B%252F%3F%23", builder.build("product-images/画+%2F?#"));
    }

    @Test
    @DisplayName("COM001_11_01_001 画像未登録")
    void allowsMissingImage() {
        assertNull(builder.build(null));
        assertNull(builder.build(""));
    }

    @Test
    @DisplayName("COM001_11_02_000 範囲外のキー")
    void rejectsUnsafePaths() {
        for (String key : List.of("private/a.png", "product-images/../a.png", "product-images//a",
                "product-images/.", "product-images/x\\y", "product-images/\n", "product-images/\ud800",
                "product-images/" + "あ".repeat(400))) {
            assertNull(builder.build(key));
        }
    }

    @Test
    @DisplayName("COM001_11_02_001 不正な配信元")
    void rejectsInvalidOrigin() {
        for (String base : List.of("http://images.example.com/", origin + "?q", origin + "path",
                "https://user@images.example.com/", "https://images.example.com:444/")) {
            assertThrows(IllegalArgumentException.class, () -> new COM001_11ProductImageUrlBuilder(base));
        }
    }
}
