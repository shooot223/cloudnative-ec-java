package com.cloudcart.api.common.auth;

import static com.cloudcart.api.common.auth.COM001_02AuthenticatedActor.ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cloudcart.api.common.context.COM001_01RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 共通受付から認証結果の引き渡しまでを検証する。<br>
 * 本人情報の保存先、公開ルートの分離、拒否時の共通応答を確認する。
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(COM001_02AuthenticationConfigurationTest.COM001_02ProbeController.class)
class COM001_02AuthenticationConfigurationTest {
    @Autowired
    private MockMvc mvc;

    /**
     * テスト時だけ認証済み主体の有無を返す。<br>
     * 受付で拒否した場合にControllerへ到達していないことも検証する。
     */
    @RestController
    static class COM001_02ProbeController {
        @GetMapping({"/api/v1/cart", "/api/v1/admin/auth/me", "/api/v1/products", "/api/v1/guest/cart"})
        String inspect(HttpServletRequest request) {
            request.setAttribute("reached", true);
            var actor = (COM001_02AuthenticatedActor) request.getAttribute(ATTRIBUTE);
            return actor == null ? "public" : actor.actorType().name();
        }
    }

    /**
     * 検証済みのヘッダーを持つ要求を作る。<br>
     * 古い主体が既にある場合の破棄も同時に確認する。
     *
     * @param path テスト用のAPIパス
     * @param admin 管理者用の検証値を設定する場合はtrue
     * @return テスト用のHTTP要求
     */
    private MockHttpServletRequestBuilder verified(String path, boolean admin) {
        return get(path).requestAttr(ATTRIBUTE, "old")
                .header("authorization", "Bearer aaa.bbb.ccc")
                .header("x-ec-verified-sub", "subject")
                .header("X-EC-Verified-Issuer", admin ? "https://admin.test" : "https://issuer.test")
                .header("X-EC-Verified-Client-Id", admin ? "admin-client" : "test-client")
                .header("X-EC-Verified-Token-Use", "access");
    }

    @Test
    void assignsActorOnlyToProtectedRoutes() throws Exception {
        mvc.perform(verified("/api/v1/cart", false)).andExpect(content().string("USER"));
        mvc.perform(verified("/api/v1/admin/auth/me", true)).andExpect(content().string("ADMIN"));
        for (String path : new String[]{"/api/v1/guest/cart", "/api/v1/products"}) {
            var result = mvc.perform(verified(path, true)).andExpect(content().string("public")).andReturn();
            assertNull(result.getRequest().getAttribute(ATTRIBUTE));
            assertNull(result.getRequest().getSession(false));
        }
    }

    @Test
    void stopsBeforeControllerAndPreservesTrackingId() throws Exception {
        rejected(verified("/api/v1/admin/auth/me", false).queryParam("actorType", "USER"), "UNAUTHENTICATED");
        rejected(verified("/api/v1/cart", false).header("Authorization", "Bearer aaa.bbb.ccc"), "UNAUTHENTICATED");
        rejected(verified("/api/v1/cart", false).header("X-EC-Verified-Sub", "subject"), "INTERNAL_ERROR");
        rejected(get("/api/v1/cart").header("Authorization", "Bearer aaa.bbb.ccc"), "INTERNAL_ERROR");
    }

    /**
     * 受付での拒否結果を照合する。<br>
     * 認証情報を応答に含めず、追跡IDを共通受付から引き継ぐことを確認する。
     *
     * @param input 不正な要求
     * @param code 期待する公開コード
     * @throws Exception HTTP処理に失敗した場合
     */
    private void rejected(MockHttpServletRequestBuilder input, String code) throws Exception {
        var result = mvc.perform(input).andExpect(status().isOk())
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.error.fieldErrors").isEmpty());
        var request = result.andReturn().getRequest();
        var context = (COM001_01RequestContext) request.getAttribute(COM001_01RequestContext.ATTRIBUTE);
        result.andExpect(jsonPath("$.requestId").value(context.requestId()));
        assertFalse(result.andReturn().getResponse().getContentAsString().contains("aaa.bbb.ccc"));
        assertNull(request.getAttribute(ATTRIBUTE));
        assertNull(request.getAttribute("reached"));
    }

    @Test
    void rejectsInvalidStartupSettings() {
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(COM001_02AuthenticationConfiguration.class, COM001_02AuthenticatedActorResolver.class)
                .withPropertyValues("app.gateway.user-issuer=user", "app.gateway.admin-issuer=admin",
                        "app.gateway.user-client-ids=user-client", "app.gateway.admin-client-ids=admin-client",
                        "app.gateway.max-authorization-length=16384");
        runner.run(context -> assertNull(context.getStartupFailure()));
        for (String invalid : new String[]{"admin-issuer=user", "user-issuer=", "admin-client-ids=",
                "user-client-ids=", "max-authorization-length=0"}) {
            runner.withPropertyValues("app.gateway." + invalid)
                    .run(context -> assertNotNull(context.getStartupFailure()));
        }
    }
}
