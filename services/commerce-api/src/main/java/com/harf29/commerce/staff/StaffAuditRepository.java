package com.harf29.commerce.staff;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class StaffAuditRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public StaffAuditRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(
        Long staffId,
        String action,
        String targetType,
        String targetKey,
        java.util.Map<String, Object> metadata
    ) {
        jdbc.update("""
            insert into staff_audit_events(
                staff_account_id, action, target_type, target_key, metadata
            )
            values (?, ?, ?, ?, ?::jsonb)
            """,
            staffId,
            action,
            targetType,
            targetKey,
            json.writeValueAsString(metadata == null ? java.util.Map.of() : metadata)
        );
    }
}
