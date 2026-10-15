package com.harf29.commerce;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class CommerceApiApplicationTests {

    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void contextLoadsAndFlywayMigrationIsApplied() {
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from platform_metadata where metadata_key = 'schema_generation'", Integer.class);
        assertThat(count).isEqualTo(1);
    }
}
