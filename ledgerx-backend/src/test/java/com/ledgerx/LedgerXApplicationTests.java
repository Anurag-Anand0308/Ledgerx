package com.ledgerx;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class LedgerXApplicationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void contextLoadsAndFlywayV1TablesExist() {
        List<String> tables = jdbcTemplate.queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                """,
                String.class
        );

        assertThat(tables).contains(
                "users",
                "refresh_tokens",
                "password_reset_tokens",
                "wallets",
                "flyway_schema_history"
        );
    }

    @Test
    void walletCheckConstraintRejectsNegativeBalance() {
        UUID userId = jdbcTemplate.queryForObject(
                """
                INSERT INTO users (email, mobile_number, full_name, password_hash, role)
                VALUES ('constraint-test@ledgerx.local', '9000000001', 'Test User', 'hash', 'CUSTOMER')
                RETURNING id
                """,
                UUID.class
        );

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO wallets (wallet_code, user_id, balance)
                VALUES ('LDX-W-NEG1', ?, ?)
                """,
                userId, new BigDecimal("-1.00")
        )).hasMessageContaining("ck_wallets_balance_non_negative");
    }
}
