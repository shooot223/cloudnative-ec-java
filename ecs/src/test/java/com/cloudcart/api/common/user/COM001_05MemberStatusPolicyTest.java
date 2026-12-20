package com.cloudcart.api.common.user;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.cloudcart.api.common.exception.COM001_08ApiException;

/**
 * COM001_05 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_05MemberStatusPolicyTest {
    private final COM001_05MemberStatusPolicy policy = new COM001_05MemberStatusPolicy();

    private void check(String state) {
        policy.checkUsable(new COM001_04UserRecord(1L, "sub", "名前", "name@example.com", state));
    }

    @Test
    @DisplayName("COM001_05_01_000 有効会員")
    void acceptsActive() {
        assertDoesNotThrow(() -> check("ACTIVE"));
    }

    @Test
    @DisplayName("COM001_05_02_000 停止中")
    void rejectsDisabled() {
        assertEquals("ACCOUNT_DISABLED", assertThrows(COM001_08ApiException.class, () -> check("DISABLED")).getMessage());
    }

    @Test
    @DisplayName("COM001_05_02_001 準備中")
    void rejectsPending() {
        assertEquals("MEMBER_NOT_READY", assertThrows(COM001_08ApiException.class, () -> check("PENDING")).getMessage());
    }

    @Test
    @DisplayName("COM001_05_02_002 想定外状態")
    void rejectsUndefined() {
        for (String status : new String[]{"active", " ACTIVE ", null, ""}) {
            assertThrows(IllegalStateException.class, () -> check(status));
        }
        assertThrows(IllegalArgumentException.class, () -> policy.checkUsable(null));
    }
}
