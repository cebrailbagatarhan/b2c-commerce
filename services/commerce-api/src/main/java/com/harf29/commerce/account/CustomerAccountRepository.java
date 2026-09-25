package com.harf29.commerce.account;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerAccountRepository {
    private final JdbcTemplate jdbc;

    public CustomerAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<CustomerAccount> findByNormalizedEmail(String normalizedEmail) {
        List<CustomerAccount> rows = jdbc.query("""
            select id, email, password_hash, email_verified_at, status
            from customer_accounts
            where normalized_email = ?
            """,
            (rs, rowNum) -> new CustomerAccount(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getObject("email_verified_at", OffsetDateTime.class) == null
                    ? null
                    : rs.getObject("email_verified_at", OffsetDateTime.class).toInstant(),
                rs.getString("status")
            ),
            normalizedEmail
        );
        return rows.stream().findFirst();
    }

    public Optional<CustomerAccount> findById(long id) {
        List<CustomerAccount> rows = jdbc.query("""
            select id, email, password_hash, email_verified_at, status
            from customer_accounts where id = ?
            """,
            (rs, rowNum) -> new CustomerAccount(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getObject("email_verified_at", OffsetDateTime.class) == null
                    ? null
                    : rs.getObject("email_verified_at", OffsetDateTime.class).toInstant(),
                rs.getString("status")
            ),
            id
        );
        return rows.stream().findFirst();
    }

    public CustomerAccount create(String email, String normalizedEmail, String passwordHash) {
        Long id = jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash)
            values (?, ?, ?)
            returning id
            """,
            Long.class,
            email,
            normalizedEmail,
            passwordHash
        );
        return findById(id).orElseThrow();
    }

    public void markVerified(long accountId) {
        jdbc.update("""
            update customer_accounts
            set email_verified_at = coalesce(email_verified_at, now()), updated_at = now()
            where id = ?
            """,
            accountId
        );
    }

    public void updatePassword(long accountId, String passwordHash) {
        jdbc.update("""
            update customer_accounts
            set password_hash = ?, updated_at = now()
            where id = ?
            """,
            passwordHash,
            accountId
        );
    }
}
