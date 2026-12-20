package com.cloudcart.api.business;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient;
import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient.COM001_06CognitoAttribute;
import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient.COM001_06CognitoUserAttributes;
import com.cloudcart.api.dto.request.APU001_01UserInitializeCommand;
import com.cloudcart.api.dto.response.APU001_01UserInitializeResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * PostgreSQLで会員登録の境界と競合処理を検証する。<br>
 * テスト専用のスキーマを使用し、外部のCognito呼び出しだけを置き換える。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "CC_TEST_DB_URL", matches = "jdbc:postgresql:.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class APU001_01UserInitializeBusinessTest {
    /** 実行ごとに作成する専用スキーマ。<br>
     * テストデータを既存の会員テーブルから分離する。
     */
    private static final String SCHEMA = "apu01_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private APU001_01UserInitializeBusiness business;
    @MockitoBean
    private COM001_06CognitoUserClient cognito;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("app.user.lock-seconds", () -> 1);
        registry.add("spring.datasource.url", () -> System.getenv("CC_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("CC_TEST_DB_USER", "postgres"));
        registry.add("spring.datasource.password", () -> System.getenv("CC_TEST_DB_PASSWORD"));
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA);
    }

    @BeforeAll
    void prepare() {
        jdbc.execute("CREATE SCHEMA " + SCHEMA);
        new ResourceDatabasePopulator(new ClassPathResource("db/users.sql")).execute(dataSource);
    }

    @AfterAll
    void cleanup() {
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @BeforeEach
    void clear() {
        jdbc.execute("TRUNCATE " + SCHEMA + ".users");
    }

    private COM001_06CognitoUserAttributes profile(String sub, String name) {
        return new COM001_06CognitoUserAttributes(List.of(
                new COM001_06CognitoAttribute("sub", sub),
                new COM001_06CognitoAttribute("name", name),
                new COM001_06CognitoAttribute("email", " user@example.com "),
                new COM001_06CognitoAttribute("email_verified", "true")));
    }

    private MockHttpServletRequestBuilder request(String sub) {
        return post("/api/v1/users/initialize").header("Authorization", "Bearer a.b.c")
                .header("X-EC-Verified-Sub", sub).header("X-EC-Verified-Issuer", "https://issuer.test")
                .header("X-EC-Verified-Client-Id", "test-client").header("X-EC-Verified-Token-Use", "access");
    }

    @Test
    @DisplayName("APU001_01_01_001 本文なしの初回登録と再取得")
    void registersOnce() throws Exception {
        when(cognito.getUser("a.b.c")).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return profile("A", " 山田　");
        });

        mvc.perform(request("A")).andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.initializationStatus").value("READY"))
                .andExpect(jsonPath("$.data.user.name").value("山田"))
                .andExpect(jsonPath("$.data.user.email").value("user@example.com"));
        var row = jdbc.queryForMap("SELECT * FROM users");
        assertEquals("ACTIVE", row.get("status"));
        assertEquals("A", row.get("cognito_sub"));
        mvc.perform(request("A")).andExpect(jsonPath("$.data.user.userId").value(row.get("id").toString()));
        assertEquals(row, jdbc.queryForMap("SELECT * FROM users"));
        verify(cognito).getUser("a.b.c");
    }

    @Test
    @DisplayName("APU001_01_02_004 メール重複時も会員を分離する")
    void separatesAccountsOnEmailConflict() throws Exception {
        jdbc.update("INSERT INTO users(cognito_sub, name, email) VALUES ('A', '先行会員', 'user@example.com')");
        var before = jdbc.queryForMap("SELECT * FROM users");
        when(cognito.getUser("a.b.c")).thenReturn(profile("B", "山田"));

        mvc.perform(request("B")).andExpect(status().isOk()).andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.error.code").value("MEMBER_CONFLICT"))
                .andExpect(jsonPath("$.error.fieldErrors").isEmpty());
        assertEquals(before, jdbc.queryForMap("SELECT * FROM users"));
    }

    @Test
    void concurrentRequestsReturnOneId() throws Exception {
        var barrier = new CyclicBarrier(2);
        when(cognito.getUser("a.b.c")).thenAnswer(call -> {
            // 両方の初回検索が0件になったところで登録を開始させる。
            barrier.await(5, TimeUnit.SECONDS);
            return profile("A", "𠮷".repeat(50));
        });
        var command = new APU001_01UserInitializeCommand("A", "a.b.c", false, null, Map.of());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> business.initialize(command));
            var second = pool.submit(() -> business.initialize(command));
            APU001_01UserInitializeResponse result = first.get(15, TimeUnit.SECONDS);
            assertEquals(result, second.get(15, TimeUnit.SECONDS));
            assertEquals("𠮷".repeat(50), result.user().name());
            assertEquals(result.user().userId(), jdbc.queryForObject("SELECT id::text FROM users", String.class));
        }
    }

    @Test
    void checksStatusOfConcurrentWinner() throws Exception {
        when(cognito.getUser("a.b.c")).thenAnswer(call -> {
            jdbc.update("""
                    INSERT INTO users(cognito_sub, name, email, status)
                    VALUES ('A', '先行会員', 'other@example.com', 'DISABLED')
                    """);
            return profile("A", "山田");
        });
        mvc.perform(request("A")).andExpect(jsonPath("$.error.code").value("ACCOUNT_DISABLED"));
        assertEquals("DISABLED", jdbc.queryForObject("SELECT status FROM users", String.class));
        assertEquals("先行会員", jdbc.queryForObject("SELECT name FROM users", String.class));
    }

    @Test
    void otherUniqueConstraintIsNotAnEmailConflict() throws Exception {
        jdbc.execute("ALTER TABLE users ADD CONSTRAINT test_name_unique UNIQUE(name)");
        try {
            jdbc.update("INSERT INTO users(cognito_sub, name, email) VALUES ('B', '山田', 'other@example.com')");
            when(cognito.getUser("a.b.c")).thenReturn(profile("A", "山田"));
            mvc.perform(request("A")).andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"));
            assertEquals("B", jdbc.queryForObject("SELECT cognito_sub FROM users", String.class));
        } finally {
            jdbc.execute("ALTER TABLE users DROP CONSTRAINT test_name_unique");
        }
    }

    @Test
    void neverReturnsReadyIfCommitFails() throws Exception {
        // RETURNINGの成功後、コミット時にだけ発生する制約違反を再現する。
        jdbc.execute("CREATE TABLE allowed_subjects (sub VARCHAR(128) PRIMARY KEY)");
        jdbc.execute("""
                ALTER TABLE users ADD CONSTRAINT deferred_sub FOREIGN KEY (cognito_sub)
                REFERENCES allowed_subjects(sub) DEFERRABLE INITIALLY DEFERRED
                """);
        try {
            when(cognito.getUser("a.b.c")).thenReturn(profile("A", "山田"));
            mvc.perform(request("A")).andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
        } finally {
            jdbc.execute("ALTER TABLE users DROP CONSTRAINT deferred_sub");
            jdbc.execute("DROP TABLE allowed_subjects");
        }
    }

    @Test
    void lockTimeoutDoesNotReportSuccessOrConflict() throws Exception {
        when(cognito.getUser("a.b.c")).thenReturn(profile("A", "山田"));
        // 別の接続で同じsubの一意制約を保持し、初回SELECTには見えない状態にする。
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO users(cognito_sub, name, email) VALUES ('A', '先行', 'first@example.com')
                    """)) {
                insert.executeUpdate();
                mvc.perform(request("A")).andExpect(status().isOk())
                        .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                        .andExpect(jsonPath("$.error.code").value("SERVICE_UNAVAILABLE"));
                verify(cognito).getUser("a.b.c");
            } finally {
                connection.rollback();
            }
        }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM users", Integer.class));
    }
}
