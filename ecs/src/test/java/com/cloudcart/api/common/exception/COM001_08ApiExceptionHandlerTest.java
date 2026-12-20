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
}
