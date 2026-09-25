package com.harf29.commerce;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class CommerceApiApplicationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void contextLoadsAndFlywayMigrationIsApplied() {
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from platform_metadata where metadata_key = 'schema_generation'", Integer.class);
        assertThat(count).isEqualTo(1);
    }
}
