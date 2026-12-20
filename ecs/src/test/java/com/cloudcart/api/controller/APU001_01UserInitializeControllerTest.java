package com.cloudcart.api.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient;
import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient.COM001_06CognitoAttribute;
import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient.COM001_06CognitoUserAttributes;
import com.cloudcart.api.common.user.COM001_04UserRecord;
import com.cloudcart.api.mapper.APU001_01UserInitializeMapper;
import com.cloudcart.api.mapper.COM001_04UserMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 会員初期化の受付からBusiness、共通応答までを検証する。<br>
 * DBとCognitoを置き換え、拒否時に不要な照会や更新がないことを確認する。
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class APU001_01UserInitializeControllerTest {
    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private COM001_04UserMapper users;
    @MockitoBean
    private APU001_01UserInitializeMapper registration;
    @MockitoBean
    private COM001_06CognitoUserClient cognito;

    private MockHttpServletRequestBuilder request() {
        return post("/api/v1/users/initialize").header("Authorization", "Bearer a.b.c")
                .header("X-EC-Verified-Sub", "A")
                .header("X-EC-Verified-Issuer", "https://issuer.test")
                .header("X-EC-Verified-Client-Id", "test-client")
                .header("X-EC-Verified-Token-Use", "access").contentType("application/json");
    }

    private COM001_06CognitoUserAttributes profile(String sub, String name, String verified) {
        return new COM001_06CognitoUserAttributes(List.of(
                new COM001_06CognitoAttribute("sub", sub), new COM001_06CognitoAttribute("name", name),
                new COM001_06CognitoAttribute("email", "user@example.com"),
                new COM001_06CognitoAttribute("email_verified", verified)));
    }

    private void rejected(MockHttpServletRequestBuilder input, String code) throws Exception {
        mvc.perform(input).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.requestId").isNotEmpty()).andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.error.code").value(code)).andExpect(jsonPath("$.error.fieldErrors").isEmpty())
                .andExpect(header().doesNotExist("Set-Cookie"));
        verifyNoInteractions(registration);
    }

    @Test
    @DisplayName("APU001_01_01_000 既存会員はDBの値を返す")
    void returnsExistingMember() throws Exception {
        when(users.selectBySub("A")).thenReturn(new COM001_04UserRecord(101L, "A", "山田", "user@example.com", "ACTIVE"));
        mvc.perform(request().content("{}")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(jsonPath("$.requestId").isNotEmpty()).andExpect(jsonPath("$.error").value(nullValue()))
                .andExpect(jsonPath("$.data.initializationStatus").value("READY"))
                .andExpect(jsonPath("$.data.user.userId").value("101"))
                .andExpect(jsonPath("$.data.user.name").value("山田"))
                .andExpect(jsonPath("$.data.user.email").value("user@example.com"))
                .andExpect(jsonPath("$.data.user", org.hamcrest.Matchers.aMapWithSize(3)));
        verify(users).selectBySub("A");
        verifyNoMoreInteractions(users, registration, cognito);
    }

    @Test
    @DisplayName("APU001_01_02_000 別の主体の属性")
    void rejectsIdentityMismatch() throws Exception {
        when(cognito.getUser("a.b.c")).thenReturn(profile("B", "山田", "true"));
        rejected(request().content("{}"), "IDENTITY_MISMATCH");
    }

    @Test
    @DisplayName("APU001_01_02_001 メール未確認")
    void rejectsUnconfirmedEmail() throws Exception {
        when(cognito.getUser("a.b.c")).thenReturn(profile("A", "山田", "false"));
        rejected(request().content("{}"), "EMAIL_CONFIRMATION_REQUIRED");
    }

    @Test
    @DisplayName("APU001_01_02_002 不要なクエリを拒否")
    void rejectsQueryBeforeLookup() throws Exception {
        rejected(request().queryParam("unexpected", "1").content("{}"), "INVALID_REQUEST");
        verifyNoInteractions(users, cognito);
    }

    @Test
    @DisplayName("APU001_01_02_003 一時的なDB接続失敗")
    void lookupFailureNeverStartsRegistration() throws Exception {
        when(users.selectBySub("A")).thenThrow(new CannotGetJdbcConnectionException("接続取得失敗"));
        mvc.perform(request().content("{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").isNotEmpty()).andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.error.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.error.message").value("会員情報を取得・準備できませんでした。再試行してください。"))
                .andExpect(jsonPath("$.error.fieldErrors").isEmpty());
        verifyNoInteractions(cognito, registration);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "\"\"", "{\"userId\":101}", "{\"sub\":\"B\"}", "{}{}", " ", "{"})
    void rejectsBodyBeforeLookup(String body) throws Exception {
        rejected(request().content(body), "INVALID_REQUEST");
        verifyNoInteractions(users, cognito);
    }

    @Test
    void delegatesToCommonReception() throws Exception {
        rejected(post("/api/v1/users/initialize"), "UNAUTHENTICATED");
        rejected(request().contentType("text/plain").content("{}"), "UNSUPPORTED_MEDIA_TYPE");
        rejected(get("/api/v1/users/initialize"), "METHOD_NOT_ALLOWED");
        verifyNoInteractions(users, cognito);
    }

    @Test
    void rejectsInvalidProfiles() throws Exception {
        var duplicate = new java.util.ArrayList<>(profile("B", "山田", "true").attributes());
        duplicate.add(duplicate.getFirst());
        when(cognito.getUser("a.b.c")).thenReturn(new COM001_06CognitoUserAttributes(duplicate))
                .thenReturn(new COM001_06CognitoUserAttributes(duplicate.subList(0, 3)))
                .thenReturn(profile("A", "山田", "TRUE"))
                .thenReturn(profile("A", "𠮷".repeat(51), "true"))
                .thenReturn(profile("A", null, "true"))
                .thenReturn(profile("A", "　", "true"));
        for (int i = 0; i < 6; i++) {
            rejected(request(), "MEMBER_PROFILE_INVALID");
        }
    }

    @Test
    void checksExistingStatusAndProfileBeforeResponding() throws Exception {
        when(users.selectBySub("A"))
                .thenReturn(new COM001_04UserRecord(1L, "A", "山田", "user@example.com", "DISABLED"))
                .thenReturn(new COM001_04UserRecord(1L, "A", "山田", "user@example.com", "PENDING"))
                .thenReturn(new COM001_04UserRecord(1L, "A", "山田", "invalid", "ACTIVE"));
        rejected(request(), "ACCOUNT_DISABLED");
        rejected(request(), "MEMBER_NOT_READY");
        rejected(request(), "INTERNAL_ERROR");
        verifyNoInteractions(cognito);
    }
}
