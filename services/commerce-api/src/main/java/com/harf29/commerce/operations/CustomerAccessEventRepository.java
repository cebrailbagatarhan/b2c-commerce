package com.harf29.commerce.operations;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerAccessEventRepository {
    private final JdbcTemplate jdbc;

    public CustomerAccessEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(
        Long accountId,
        String emailHash,
        String eventType,
        String clientHash
    ) {
        jdbc.update("""
            insert into customer_access_events(
                account_id, email_hash, event_type, client_hash
            )
            values (?, ?, ?, ?)
            """,
            accountId,
            emailHash,
            eventType,
            clientHash
        );
    }
}
