package com.cloudcart.api.mapper;

import static org.junit.jupiter.api.Assertions.*;

import com.cloudcart.api.common.admin.COM002_01AdminAccessService;
import com.cloudcart.api.common.auth.COM001_02AuthenticatedActor;
import com.cloudcart.api.common.auth.COM001_02ExpectedActor;
import com.cloudcart.api.common.exception.COM001_08ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理者の検索SQLと権限の再確認を検証する。<br>
 * PostgreSQLの一時テーブルを同一トランザクションで使用し、終了時に破棄する。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "CC_TEST_DB_URL", matches = "jdbc:postgresql:.*")
class COM002_01AdminMapperTest {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private COM002_01AdminAccessService service;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("CC_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("CC_TEST_DB_USER", "postgres"));
        registry.add("spring.datasource.password", () -> System.getenv("CC_TEST_DB_PASSWORD"));
    }

    @Test
    @Transactional
    void readsOnlyExactSubjectAndRechecksStatus() {
        jdbc.execute("SET LOCAL search_path TO pg_temp");
        jdbc.execute("""
                CREATE TEMP TABLE admins (
                    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                    cognito_sub VARCHAR(128) NOT NULL CONSTRAINT uk_admins_cognito_sub UNIQUE,
                    email VARCHAR(254) NOT NULL UNIQUE,
                    display_name VARCHAR(50) NOT NULL,
                    role VARCHAR(30) NOT NULL DEFAULT 'MASTER_ADMIN' CHECK (role = 'MASTER_ADMIN'),
                    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
                    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP
                ) ON COMMIT DROP
                """);
        jdbc.update("""
                INSERT INTO pg_temp.admins(cognito_sub, email, display_name)
                VALUES ('A', 'first@example.com', '管理者'), ('a', 'second@example.com', '別の管理者')
                """);
        var actor = new COM001_02AuthenticatedActor(COM001_02ExpectedActor.ADMIN, "A", "issuer", "client", "token");
        var admin = service.requireActiveAdmin(actor);
        assertEquals(1L, admin.adminId());
        assertEquals("管理者", admin.displayName());
        jdbc.update("UPDATE pg_temp.admins SET status='DISABLED' WHERE id=1");
        assertEquals("FORBIDDEN", assertThrows(COM001_08ApiException.class,
                () -> service.requireActiveAdmin(actor)).getMessage());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM pg_temp.admins", Integer.class));
    }
}
