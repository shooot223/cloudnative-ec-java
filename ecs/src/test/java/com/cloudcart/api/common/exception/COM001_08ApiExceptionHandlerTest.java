package com.cloudcart.api.common.exception;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import com.cloudcart.api.common.context.COM001_01RequestContext;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory;
import java.io.IOException;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * 会員照会失敗時の共通応答を検証する。<br>
 * 一時障害とSQL不備を区別し、障害詳細が外部に出ないことを確認する。
 */
class COM001_08ApiExceptionHandlerTest {
    @Test
    void classifiesLookupFailuresWithoutExposingDatabaseDetails() throws IOException {
        var json = JsonMapper.builder().build();
        var handler = new COM001_08ApiExceptionHandler(new COM001_07ApiResponseFactory(),
                mock(COM001_09ApplicationLogWriter.class), json);
        var context = new COM001_01RequestContext(UUID.randomUUID().toString());
        for (Exception failure : new Exception[]{new CannotGetJdbcConnectionException("接続情報"),
                new QueryTimeoutException("接続情報"), new RuntimeException(new SQLException("接続情報", "57014")),
                new SQLException("接続情報", "42601")}) {
            var response = new MockHttpServletResponse();
            handler.handleFilterFailure(failure, context, "3.4", new MockHttpServletRequest(), response);
            var body = json.readTree(response.getContentAsByteArray());
            assertEquals(200, response.getStatus());
            assertEquals(context.requestId(), body.get("requestId").asString());
            assertTrue(body.get("data").isNull());
            assertEquals(failure instanceof SQLException ? "INTERNAL_ERROR" : "SERVICE_UNAVAILABLE",
                    body.at("/error/code").asString());
            assertTrue(body.at("/error/fieldErrors").isEmpty());
            assertFalse(response.getContentAsString().contains("接続情報"));
        }
    }

    private void verifyResponse(Exception failure, String expected) throws IOException {
        var json = JsonMapper.builder().build();
        var handler = new COM001_08ApiExceptionHandler(new COM001_07ApiResponseFactory(),
                mock(COM001_09ApplicationLogWriter.class), json);
        var response = new MockHttpServletResponse();
        handler.handleFilterFailure(failure, new COM001_01RequestContext("req-001"), "3.4",
                new MockHttpServletRequest(), response);
        var body = json.readTree(response.getContentAsByteArray());
        assertEquals(200, response.getStatus());
        assertEquals("req-001", body.get("requestId").asString());
        assertTrue(body.get("data").isNull());
        assertEquals(expected, body.at("/error/code").asString());
        assertTrue(body.at("/error/fieldErrors").isEmpty());
        assertFalse(response.getContentAsString().contains("test-secret"));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("COM001_08_01_000 業務例外を変換")
    void preservesForbidden() throws IOException {
        verifyResponse(new COM001_08ApiException(COM001_08ApiException.COM001_08ErrorCode.FORBIDDEN, null), "FORBIDDEN");
    }

    @Test
    @org.junit.jupiter.api.DisplayName("COM001_08_02_000 不正JSON")
    void rejectsInvalidJson() throws IOException {
        var failure = assertThrows(tools.jackson.core.JacksonException.class,
                () -> JsonMapper.builder().build().readTree("{test-secret}"));
        verifyResponse(failure, "INVALID_REQUEST");
    }

    @Test
    @org.junit.jupiter.api.DisplayName("COM001_08_02_001 予期しない例外")
    void hidesDetails() throws IOException {
        verifyResponse(new RuntimeException("test-secret"), "INTERNAL_ERROR");
    }

    @Test
    void fallsBackOnceWithoutDiscardingHeaders() throws IOException {
        var factory = mock(COM001_07ApiResponseFactory.class);
        org.mockito.Mockito.when(factory.failure(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("test-secret"));
        var json = JsonMapper.builder().build();
        var handler = new COM001_08ApiExceptionHandler(factory, mock(COM001_09ApplicationLogWriter.class), json);
        var response = new MockHttpServletResponse();
        response.setHeader("Access-Control-Allow-Origin", "https://example.com");
        var request = new MockHttpServletRequest();
        handler.handleFilterFailure(new RuntimeException(), null, "3.4", request, response);
        var first = response.getContentAsString();
        handler.handleFilterFailure(new RuntimeException(), null, "3.4", request, response);
        assertEquals(first, response.getContentAsString());
        assertEquals("https://example.com", response.getHeader("Access-Control-Allow-Origin"));
        var data = json.readTree(first);
        assertEquals(36, data.get("requestId").asString().length());
        assertEquals("INTERNAL_ERROR", data.at("/error/code").asString());
        assertFalse(first.contains("test-secret"));
        org.mockito.Mockito.verify(factory).failure(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any());
    }
}
