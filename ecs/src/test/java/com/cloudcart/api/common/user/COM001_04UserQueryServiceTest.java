package com.cloudcart.api.common.user;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.cloudcart.api.mapper.COM001_04UserMapper;
import java.sql.SQLTimeoutException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

/**
 * 会員検索の内部契約を検証する。<br>
 * Mapperを置き換え、未登録と障害の区別、照会回数、取得項目の整合性を確認する。
 */
class COM001_04UserQueryServiceTest {
    private final COM001_04UserMapper mapper = mock(COM001_04UserMapper.class);
    private final COM001_04UserQueryService service = new COM001_04UserQueryService(mapper);
    private final String sub = UUID.randomUUID().toString();

    @Test
    @DisplayName("COM001_04_01_000 利用停止中の会員も取得する")
    void returnsDisabledMemberWithoutModification() {
        var member = new COM001_04UserRecord(101L, sub, "会員", "user@example.com", "DISABLED");
        when(mapper.selectBySub(sub)).thenReturn(member);

        assertSame(member, service.findBySub(sub).orElseThrow());
        verify(mapper).selectBySub(sub);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    @DisplayName("COM001_04_01_001 未登録の場合は空を返す")
    void returnsEmptyOnlyForMissingMember() {
        when(mapper.selectBySub(sub)).thenReturn(null);

        assertEquals(Optional.empty(), service.findBySub(sub));
        verify(mapper).selectBySub(sub);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    @DisplayName("COM001_04_02_000 内部引数が不正な場合は照会しない")
    void rejectsInvalidSubBeforeLookup() {
        for (String invalid : new String[]{null, "", " \t　", "x".repeat(129)}) {
            assertThrows(IllegalArgumentException.class, () -> service.findBySub(invalid));
        }
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("COM001_04_02_001 接続取得タイムアウトを原因ごと伝播する")
    void propagatesConnectionFailureWithoutRetry() {
        var cause = new SQLTimeoutException();
        var failure = new CannotGetJdbcConnectionException("接続取得失敗", cause);
        when(mapper.selectBySub(sub)).thenThrow(failure);

        var actual = assertThrows(CannotGetJdbcConnectionException.class, () -> service.findBySub(sub));
        assertSame(failure, actual);
        assertSame(cause, actual.getCause());
        verify(mapper).selectBySub(sub);
    }

    @Test
    void preservesMaximumLengthSubAndUnknownStatus() {
        String key = " " + "𠮷".repeat(126) + " ";
        var row = new COM001_04UserRecord(1L, key, " 会員 ", "User@example.com", "UNKNOWN");
        when(mapper.selectBySub(key)).thenReturn(row);
        assertSame(row, service.findBySub(key).orElseThrow());
    }

    @Test
    void rejectsMissingOrMismatchedColumns() {
        for (var row : List.of(
                new COM001_04UserRecord(null, sub, "氏名", "a@example.com", "ACTIVE"),
                new COM001_04UserRecord(1L, null, "氏名", "a@example.com", "ACTIVE"),
                new COM001_04UserRecord(1L, "other", "氏名", "a@example.com", "ACTIVE"),
                new COM001_04UserRecord(1L, sub, null, "a@example.com", "ACTIVE"),
                new COM001_04UserRecord(1L, sub, "氏名", null, "ACTIVE"),
                new COM001_04UserRecord(1L, sub, "氏名", "a@example.com", null))) {
            when(mapper.selectBySub(sub)).thenReturn(row);
            assertThrows(IllegalStateException.class, () -> service.findBySub(sub));
        }
    }
}
