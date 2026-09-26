package com.harf29.commerce.staff;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StaffRepository {
    private final JdbcTemplate jdbc;

    public StaffRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long count() {
        Long value = jdbc.queryForObject("select count(*) from staff_accounts", Long.class);
        return value == null ? 0 : value;
    }

    public Optional<StaffAccount> findByNormalizedEmail(String email) {
        return jdbc.query("""
            select id, email, normalized_email, password_hash, status,
                   created_at, updated_at
            from staff_accounts
            where normalized_email = ?
            """, this::map, email).stream().findFirst();
    }

    public Optional<StaffAccount> findById(long id) {
        return jdbc.query("""
            select id, email, normalized_email, password_hash, status,
                   created_at, updated_at
            from staff_accounts
            where id = ?
            """, this::map, id).stream().findFirst();
    }

    public StaffAccount createAdmin(String email, String passwordHash) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash)
            values (?, ?, ?)
            returning id
            """, Long.class, email, normalize(email), passwordHash);
        ensureAdminRoles(id);
        return findById(id).orElseThrow();
    }

    public void updatePassword(long staffId, String passwordHash) {
        jdbc.update("""
            update staff_accounts
            set password_hash = ?, status = 'ACTIVE', updated_at = now()
            where id = ?
            """, passwordHash, staffId);
    }

    public void ensureAdminRoles(long staffId) {
        jdbc.update("""
            insert into staff_account_roles(staff_account_id, role)
            values (?, 'ADMIN'), (?, 'MANAGEMENT')
            on conflict do nothing
            """, staffId, staffId);
    }

    public void ensureFullAccessRoles(long staffId) {
        jdbc.update("""
            insert into staff_account_roles(staff_account_id, role)
            values
              (?, 'ADMIN'),
              (?, 'MANAGEMENT'),
              (?, 'SUPPORT'),
              (?, 'WAREHOUSE'),
              (?, 'CONTENT')
            on conflict do nothing
            """, staffId, staffId, staffId, staffId, staffId);
    }

    public Set<String> roles(long staffId) {
        List<String> rows = jdbc.queryForList("""
            select role
            from staff_account_roles
            where staff_account_id = ?
            order by role
            """, String.class, staffId);
        return new LinkedHashSet<>(rows);
    }

    public List<StaffAccount> list() {
        return jdbc.query("""
            select id, email, normalized_email, password_hash, status,
                   created_at, updated_at
            from staff_accounts
            order by created_at, id
            """, this::map);
    }

    private StaffAccount map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new StaffAccount(
            rs.getLong("id"),
            rs.getString("email"),
            rs.getString("normalized_email"),
            rs.getString("password_hash"),
            rs.getString("status"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    public static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public record StaffAccount(
        long id,
        String email,
        String normalizedEmail,
        String passwordHash,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}
}
