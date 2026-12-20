package com.cloudcart.api.mapper;

import static org.junit.jupiter.api.Assertions.*;

import com.cloudcart.api.common.user.COM001_04UserQueryService;
import com.cloudcart.api.common.user.COM001_04UserRecord;
import java.util.UUID;
import org.apache.ibatis.exceptions.TooManyResultsException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQLで会員検索のSQLとトランザクション参加を検証する。<br>
 * テスト専用スキーマのみを使用し、既存の会員テーブルにはアクセスしない。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "CC_TEST_DB_URL", matches = "jdbc:postgresql:.*")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class COM001_04UserMapperTest {
    /**
     * 今回のテスト専用スキーマ名。<br>
     * 同時実行する別のテストと検索対象を分離する。
     */
    private static final String SCHEMA = "com04_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private COM001_04UserQueryService users;
    @Autowired
    private PlatformTransactionManager manager;

    /**
     * テスト用DBの接続先と検索先を指定する。<br>
     * 接続プールの全接続に同じ専用スキーマを使う。
     *
     * @param registry テスト用プロパティの登録先
     */
    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("CC_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("CC_TEST_DB_USER", "postgres"));
        registry.add("spring.datasource.password", () -> System.getenv("CC_TEST_DB_PASSWORD"));
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA);
    }

    @BeforeAll
    void prepare() {
        jdbc.execute("CREATE SCHEMA " + SCHEMA);
        jdbc.execute("""
                CREATE TABLE users (
                    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                    cognito_sub VARCHAR(128) NOT NULL CONSTRAINT uk_users_cognito_sub UNIQUE,
                    name VARCHAR(50) NOT NULL,
                    email VARCHAR(254) NOT NULL UNIQUE,
                    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED','PENDING')),
                    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
    }

    @AfterAll
    void cleanup() {
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void mapsAllColumnsAndMatchesSubExactly() {
        for (String state : new String[]{"ACTIVE", "DISABLED", "PENDING"}) {
            String sub = "Subject-" + state;
            String email = state + "@example.com";
            Long id = jdbc.queryForObject("""
                    INSERT INTO users (cognito_sub, name, email, status) VALUES (?, ' 会員 ', ?, ?) RETURNING id
                    """, Long.class, sub, email, state);
            var expected = new COM001_04UserRecord(id, sub, " 会員 ", email, state);

            assertEquals(expected, users.findBySub(sub).orElseThrow());
            assertTrue(users.findBySub("subject-" + state).isEmpty());
            assertTrue(users.findBySub(sub + " ").isEmpty());
            assertTrue(users.findBySub(email).isEmpty());
        }
        assertTrue(users.findBySub("x' OR '1'='1").isEmpty());
    }

    @Test
    void seesSeparateCommitAfterInitialMiss() {
        var reader = new TransactionTemplate(manager);
        reader.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        var writer = new TransactionTemplate(manager);
        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        // 同じ読取トランザクションで別接続のコミット前後を照会する。
        reader.executeWithoutResult(tx -> {
            assertTrue(users.findBySub("race").isEmpty());
            writer.executeWithoutResult(other -> jdbc.update("""
                    INSERT INTO users (cognito_sub, name, email) VALUES ('race', '先行', 'race@example.com')
                    """));
            assertEquals("先行", users.findBySub("race").orElseThrow().name());
        });
    }

    @Test
    void participatesInCallerTransaction() {
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            jdbc.update("INSERT INTO users (cognito_sub, name, email) VALUES ('local', '本人', 'local@example.com')");
            assertTrue(users.findBySub("local").isPresent());
            tx.setRollbackOnly();
        });
        assertTrue(users.findBySub("local").isEmpty());
    }

    @Test
    void rejectsDuplicateRowsInsteadOfReturningFirst() {
        // 専用スキーマ内でだけ一意制約の欠落を再現し、DDLごとロールバックする。
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            jdbc.execute("ALTER TABLE users DROP CONSTRAINT uk_users_cognito_sub");
            jdbc.update("""
                    INSERT INTO users (cognito_sub, name, email)
                    VALUES ('dup', '一人目', 'first@example.com'), ('dup', '二人目', 'second@example.com')
                    """);
            var failure = assertThrows(RuntimeException.class, () -> users.findBySub("dup"));
            assertInstanceOf(TooManyResultsException.class, NestedExceptionUtils.getMostSpecificCause(failure));
        });
    }
}
