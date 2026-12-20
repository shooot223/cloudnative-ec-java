package com.cloudcart.api.common.cursor;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.cloudcart.api.common.cursor.COM001_12CursorCodec.*;
import com.cloudcart.api.common.exception.COM001_08ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * COM001_12 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_12CursorCodecTest {
    private final COM001_12CursorContext products = new COM001_12CursorContext(
            "APU002_01", Map.of("keyword", "coffee"), null, null);
    private final COM001_12CursorKey key = new COM001_12CursorKey(60L, null, null, null);
    private final Instant start = Instant.parse("2026-11-17T09:30:00.123Z");

    private COM001_12CursorCodec at(long seconds) {
        return new COM001_12CursorCodec(new byte[32], Clock.fixed(start.plusSeconds(seconds), ZoneOffset.UTC));
    }

    @Test
    @DisplayName("COM001_12_01_000 同一条件の往復")
    void roundTrips() {
        var token = at(0).encode(key, products, Optional.empty());
        assertEquals(key, at(0).decode(token, products).orElseThrow().key());
        assertTrue(at(0).decode(null, products).isEmpty());
    }

    @Test
    @DisplayName("COM001_12_01_001 期限直前")
    void retainsFirstExpiry() {
        var token = at(0).encode(key, products, Optional.empty());
        var previous = at(1799).decode(token, products);
        var next = at(1799).encode(new COM001_12CursorKey(30L, null, null, null), products, previous);
        assertThrows(COM001_08ApiException.class, () -> at(1800).decode(next, products));
        assertThrows(COM001_08ApiException.class, () -> at(1800).assertNotExpired(previous.orElseThrow()));
    }

    @Test
    @DisplayName("COM001_12_02_000 期限ちょうど")
    void rejectsAtDeadline() {
        var token = at(0).encode(key, products, Optional.empty());
        assertEquals("CURSOR_INVALID", assertThrows(COM001_08ApiException.class,
                () -> at(1800).decode(token, products)).getMessage());
    }

    @Test
    @DisplayName("COM001_12_02_001 署名・用途不一致")
    void rejectsWrongSignatureAndScope() {
        var token = at(0).encode(key, products, Optional.empty());
        int pos = token.indexOf('.') + 1;
        String changed = token.substring(0, pos) + (token.charAt(pos) == 'a' ? "b" : "a") + token.substring(pos + 1);
        var other = new COM001_12CursorContext("APA002_01", products.conditions(), null, null);
        assertEquals("CURSOR_INVALID", assertThrows(COM001_08ApiException.class,
                () -> at(0).decode(changed, products)).getMessage());
        assertEquals("CURSOR_INVALID", assertThrows(COM001_08ApiException.class,
                () -> at(0).decode(token, other)).getMessage());
    }

    @Test
    void bindsCompositeKeysToActorAndConditions() {
        for (String scope : java.util.List.of("APU005_01", "APA003_01", "APU006_02", "APA004_01")) {
            boolean orders = scope.equals("APU005_01") || scope.equals("APA003_01");
            Map<String, String> conditions = switch (scope) {
                case "APU005_01" -> Map.of();
                case "APA003_01" -> Map.of("keyword", "日本語\n", "status", "");
                default -> Map.of("status", "PROCESSING");
            };
            String actor = scope.startsWith("APA") ? "ADMIN" : "USER";
            var context = new COM001_12CursorContext(scope, conditions, actor, 1L);
            var other = new COM001_12CursorContext(scope, conditions, actor, 2L);
            var boundary = orders ? new COM001_12CursorKey(101L, start, null, null)
                    : new COM001_12CursorKey(null, start, scope.equals("APA004_01") ? 0 : null, UUID.randomUUID());
            String token = at(0).encode(boundary, context, Optional.empty());
            assertEquals(boundary, at(0).decode(token, context).orElseThrow().key());
            assertThrows(COM001_08ApiException.class, () -> at(0).decode(token, other));
        }
    }

    @Test
    void rejectsWrongConditionsAndInvalidServerInput() {
        var token = at(0).encode(key, products, Optional.empty());
        var other = new COM001_12CursorContext("APU002_01", Map.of("keyword", "tea"), null, null);
        assertThrows(COM001_08ApiException.class, () -> at(0).decode(token, other));
        var previous = at(0).decode(token, products);
        assertEquals("INTERNAL_ERROR", assertThrows(COM001_08ApiException.class,
                () -> at(0).encode(key, other, previous)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> new COM001_12CursorCodec(new byte[31], Clock.systemUTC()));
        for (String value : java.util.List.of("", " ", "a.b", token + "=", "a".repeat(2049))) {
            assertEquals("CURSOR_INVALID", assertThrows(COM001_08ApiException.class,
                    () -> at(0).decode(value, products)).getMessage());
        }
    }
}
