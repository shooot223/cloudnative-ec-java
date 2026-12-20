package com.cloudcart.api.common.http;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cloudcart.api.controller.COM001_07BaseController;
import com.cloudcart.api.common.response.COM001_07ApiResponseFactory;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 受付から共通応答までをMVCで検証する。<br>
 * ルート判定とOrigin検証がDTO変換や業務処理に先行することを確認する。
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(COM001_10HttpConfigurationTest.COM001_10ProbeController.class)
class COM001_10HttpConfigurationTest {
    @Autowired
    private MockMvc mvc;

    /** 受付確認用の型。<br>実際の業務データは使用しない。
     *
     * @param quantity 数量
     */
    record COM001_10Quantity(Integer quantity) {}

    /** 共通受付のテスト用Controller。<br>引数解決後にだけ到達記録を残す。 */
    @RestController
    static class COM001_10ProbeController extends COM001_07BaseController {
        COM001_10ProbeController(COM001_07ApiResponseFactory factory, HttpServletRequest request) {
            super(factory, request);
        }

        @PostMapping("/api/v1/guest/cart/probe/{id}")
        ResponseEntity<?> probe(@COM001_10ApiInput COM001_10ParsedHttpInput<COM001_10Quantity> input,
                HttpServletRequest request) {
            request.setAttribute("reached", true);
            return success(Map.of("id",
                    input.pathVariables().get("id"), "q", input.query().get("q"), "qty", input.body().quantity()));
        }
    }

    @Test
    void keepsRepeatedQueryAndPathAsText() throws Exception {
        mvc.perform(post("/api/v1/guest/cart/probe/001").queryParam("q", "one", "two")
                .header("Origin", "https://cloudcart-lab.click:443")
                .contentType("application/json").content("{\"quantity\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.data.id").value("001")).andExpect(jsonPath("$.data.q[1]").value("two"))
                .andExpect(jsonPath("$.data.qty").value(2));
    }

    @Test
    void rejectsBeforeController() throws Exception {
        String path = "/api/v1/guest/cart/probe/001";
        mvc.perform(post(path).content("{")).andExpect(status().isOk())
                .andExpect(jsonPath("$.error.code").value("CSRF_VALIDATION_FAILED"))
                .andExpect(request().attribute("reached", org.hamcrest.Matchers.nullValue()));
        mvc.perform(post(path).header("Origin", "https://cloudcart-lab.click").contentType("application/json")
                .content("{\"quantity\":2,\"isAdmin\":true}"))
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"))
                .andExpect(request().attribute("reached", org.hamcrest.Matchers.nullValue()));
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"));
        mvc.perform(get("/api/v1/undefined")).andExpect(status().isOk())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }
}
