package com.cloudcart.api.common.admin;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import com.cloudcart.api.common.auth.COM001_02AuthenticatedActor;
import com.cloudcart.api.common.auth.COM001_02ExpectedActor;
import com.cloudcart.api.common.exception.COM001_08ApiException;
import com.cloudcart.api.mapper.COM002_01AdminMapper;
import com.cloudcart.api.mapper.COM002_01AdminMapper.COM002_01AdminRecord;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

/**
 * COM002_01 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM002_01AdminAccessServiceTest {
    private final COM002_01AdminMapper mapper = mock(COM002_01AdminMapper.class);
    private final COM002_01AdminAccessService access = new COM002_01AdminAccessService(mapper);
    private final COM001_02AuthenticatedActor actor = new COM001_02AuthenticatedActor(
            COM001_02ExpectedActor.ADMIN, "sub", "issuer", "client", "token");

    @Test
    @DisplayName("COM002_01_01_000 利用可能な管理者")
    void acceptsActiveMaster() {
        when(mapper.selectBySub("sub")).thenReturn(new COM002_01AdminRecord(1L, "管理者", "MASTER_ADMIN", "ACTIVE"));
        var admin = access.requireActiveAdmin(actor);
        assertEquals(1L, admin.adminId());
        assertEquals("管理者", admin.displayName());
        verify(mapper).selectBySub("sub");
        verifyNoMoreInteractions(mapper);
    }

    @Test
    @DisplayName("COM002_01_02_000 未登録と権限なし")
    void refusesMissingDisabledOrUnknownRole() {
        when(mapper.selectBySub("sub")).thenReturn(null)
                .thenReturn(new COM002_01AdminRecord(1L, null, "MASTER_ADMIN", "DISABLED"))
                .thenReturn(new COM002_01AdminRecord(1L, null, "UNKNOWN", "ACTIVE"));
        for (int i = 0; i < 3; i++) {
            assertEquals("FORBIDDEN", assertThrows(COM001_08ApiException.class,
                    () -> access.requireActiveAdmin(actor)).getMessage());
        }
    }

    @Test
    @DisplayName("COM002_01_02_001 会員主体の誤受渡し")
    void rejectsMemberBeforeLookup() {
        var member = new COM001_02AuthenticatedActor(COM001_02ExpectedActor.USER, "sub", "issuer", "client", "token");
        assertEquals("INTERNAL_ERROR", assertThrows(COM001_08ApiException.class,
                () -> access.requireActiveAdmin(member)).getMessage());
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("COM002_01_02_002 DB障害")
    void propagatesConnectionFailure() {
        var failure = new CannotGetJdbcConnectionException("接続失敗");
        when(mapper.selectBySub("sub")).thenThrow(failure);
        assertSame(failure, assertThrows(CannotGetJdbcConnectionException.class, () -> access.requireActiveAdmin(actor)));
    }
}
