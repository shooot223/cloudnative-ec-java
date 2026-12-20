package com.cloudcart.api.common.context;

import static org.junit.jupiter.api.Assertions.*;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import org.slf4j.MDC;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 組み込みServletコンテナでフィルターの登録範囲と例外応答を確認する。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(COM001_01RequestContextConfigurationTest.COM001_01ProbeController.class)
class COM001_01RequestContextConfigurationTest {
    @LocalServerPort
    private int port;

    /** テスト時だけ要求属性と同期ログのIDを照合する。 */
    @RestController
    static class COM001_01ProbeController {
        @GetMapping("/api/v1/rejected")
        String reject() {
            throw new COM001_08ApiException(COM001_08ErrorCode.UNAUTHENTICATED,
                    new IllegalArgumentException("内部情報"));
        }

        @GetMapping({"/api/v1/check", "/api/v10/check", "/outside"})
        String inspect(HttpServletRequest request) {
            var context = (COM001_01RequestContext) request.getAttribute(COM001_01RequestContext.ATTRIBUTE);
            return context == null ? "absent" : context.requestId() + "/" + MDC.get("requestId");
        }
    }

    @Test
    void limitsTrackingToApiV1() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            for (String path : new String[]{"/api/v1/check", "/api/v10/check", "/outside"}) {
                var uri = URI.create("http://127.0.0.1:" + port + path);
                var response = client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                if (path.equals("/api/v1/check")) {
                    String[] ids = response.body().split("/");
                    assertEquals(2, ids.length);
                    assertEquals(36, ids[0].length());
                    assertEquals(ids[0], ids[1]);
                } else {
                    assertEquals("absent", response.body());
                }
            }
        }
    }

    @Test
    void preservesClassifiedErrorThroughServlet() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var uri = URI.create("http://127.0.0.1:" + port + "/api/v1/rejected");
            var response = client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            var body = JsonMapper.builder().build().readTree(response.body());
            assertEquals(36, body.get("requestId").asString().length());
            assertEquals("UNAUTHENTICATED", body.at("/error/code").asString());
            assertEquals("ログイン状態を確認できませんでした。再度ログインしてください。",
                    body.at("/error/message").asString());
            assertFalse(response.body().contains("内部情報"));
        }
    }
}
