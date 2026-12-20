package com.cloudcart.api.common.context;

import static com.cloudcart.api.common.context.COM001_01RequestContext.ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import com.cloudcart.api.common.exception.COM001_08ApiExceptionHandler;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory;
import jakarta.servlet.FilterChain;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/** 同期受付の要求分離、例外経路、応答の保持を検証する。 */
class COM001_01RequestContextFilterTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final COM001_09ApplicationLogWriter logs = mock(COM001_09ApplicationLogWriter.class);
    private final COM001_08ApiExceptionHandler errors = spy(new COM001_08ApiExceptionHandler(
            new COM001_07ApiResponseFactory(), logs, json));
    private final COM001_01RequestContextFilter filter =
            new COM001_01RequestContextFilter(UUID::randomUUID, errors, logs);
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/test");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void verifyCleanup() {
        MDC.remove("dbStatus");
        assertNull(MDC.get("requestId"));
    }

    @Test
    @DisplayName("COM001_01_01_000 同じスレッドでも要求ごとに別の追跡IDを共有する")
    void assignsIndependentIds() throws Exception {
        MDC.put("dbStatus", "READ_ONLY");
        String first = invoke(null);
        assertNotEquals(first, invoke(null));
        assertEquals("READ_ONLY", MDC.get("dbStatus"));
    }

    /**
     * 要求を実行し、処理中と終了後の追跡情報を照合する。
     * @param barrier 並行処理時の合流点。逐次実行時はnull
     * @return サーバーが生成したUUID
     * @throws Exception フィルター実行に失敗した場合
     */
    private String invoke(CyclicBarrier barrier) throws Exception {
        var input = new MockHttpServletRequest("GET", "/api/v1/test");
        String external = UUID.randomUUID().toString();
        input.addHeader("X-Request-Id", external);
        input.addHeader("requestId", external);
        filter.doFilter(input, new MockHttpServletResponse(), (req, res) -> {
            var context = assertInstanceOf(COM001_01RequestContext.class, req.getAttribute(ATTRIBUTE));
            if (barrier != null) {
                try {
                    barrier.await(5, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
            assertEquals(context.requestId(), MDC.get("requestId"));
            assertEquals(context.requestId(), UUID.fromString(context.requestId()).toString());
            assertNotEquals(external, context.requestId());
        });
        assertNull(MDC.get("requestId"));
        return ((COM001_01RequestContext) input.getAttribute(ATTRIBUTE)).requestId();
    }

    @Test
    @DisplayName("COM001_01_01_001 後続が生成した業務エラー本文を保持する")
    void preservesResponse() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        String body = "{\"error\":{\"code\":\"INVALID_REQUEST\"}}";
        doAnswer(call -> {
            response.setStatus(200);
            response.getWriter().write(body);
            return null;
        }).when(chain).doFilter(request, response);

        filter.doFilter(request, response, chain);

        verify(chain, times(1)).doFilter(request, response);
        assertEquals(200, response.getStatus());
        assertEquals(body, response.getContentAsString());
        verifyNoInteractions(errors);
        verify(logs, times(2)).request(anyString(), isNull(), isNull(), any(), any());
        verifyNoMoreInteractions(logs);
    }

    @Test
    @DisplayName("COM001_01_02_000 未確定の例外を一度だけ共通処理へ渡す")
    void handlesExceptionOnce() throws Exception {
        var cause = new RuntimeException("非公開情報");
        filter.doFilter(request, response, (req, res) -> {
            response.setHeader("X-Content-Type-Options", "nosniff");
            res.getWriter().write("破棄する本文");
            throw cause;
        });
        var context = (COM001_01RequestContext) request.getAttribute(ATTRIBUTE);
        verify(errors).handleFilterFailure(cause, context, "3.4", request, response);
        verifyNoMoreInteractions(errors);
        verify(logs).recordFailure(context, "3.4", "INTERNAL_ERROR");
        assertEquals(200, response.getStatus());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        var body = json.readTree(response.getContentAsByteArray());
        assertEquals(context.requestId(), body.get("requestId").asString());
        assertTrue(body.get("data").isNull());
        assertEquals("INTERNAL_ERROR", body.at("/error/code").asString());
        assertEquals("処理を完了できませんでした。", body.at("/error/message").asString());
        assertTrue(body.at("/error/fieldErrors").isEmpty());
        assertFalse(response.getContentAsString().contains("非公開情報"));
    }

    @Test
    @DisplayName("COM001_01_02_001 送信済みの場合は記録だけ行う")
    void leavesCommittedResponseAlone() throws Exception {
        filter.doFilter(request, response, (req, res) -> {
            response.setStatus(202);
            res.getWriter().write("sent");
            res.flushBuffer();
            throw new IOException();
        });
        assertEquals(202, response.getStatus());
        assertEquals("sent", response.getContentAsString());
        verifyNoInteractions(errors);
        verify(logs).recordFailure((COM001_01RequestContext) request.getAttribute(ATTRIBUTE), "3.4", null);
    }

    @Test
    void separatesConcurrentRequests() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> invoke(barrier));
            var second = pool.submit(() -> invoke(barrier));
            assertNotEquals(first.get(), second.get());
        }
    }

    @Test
    void neverRetriesIdGeneration() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var broken = new COM001_01RequestContextFilter(() -> {
            calls.incrementAndGet();
            throw new IllegalStateException();
        }, errors, logs);
        broken.doFilter(request, response, (req, res) -> fail());
        assertEquals(1, calls.get());
        verify(logs).recordFailure(null, "3.2", "INTERNAL_ERROR");
        assertEquals("unavailable", json.readTree(response.getContentAsByteArray()).get("requestId").asString());
    }

    @Test
    void keepsGeneratedIdOnAttributeFailure() throws Exception {
        var input = spy(request);
        doThrow(new IllegalStateException()).when(input).setAttribute(eq(ATTRIBUTE), any());
        filter.doFilter(input, response, (req, res) -> fail());
        String id = json.readTree(response.getContentAsByteArray()).get("requestId").asString();
        verify(logs).recordFailure(new COM001_01RequestContext(id), "3.3", "INTERNAL_ERROR");
        assertEquals(36, id.length());
    }

    @Test
    void propagatesWriteFailureWithoutRetry() throws Exception {
        var broken = spy(response);
        doThrow(new IOException()).when(broken).getOutputStream();
        assertThrows(IOException.class, () -> filter.doFilter(request, broken, (req, res) -> {
            throw new COM001_08ApiException(COM001_08ErrorCode.UNAUTHENTICATED, null);
        }));
        verify(broken, times(1)).getOutputStream();
        verify(logs).recordFailure(any(), eq("3.4"), eq("UNAUTHENTICATED"));
    }
}
