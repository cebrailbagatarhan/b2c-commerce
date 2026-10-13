package com.harf29.commerce.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerAccountRepository {
    private static final String COLUMNS =
        "id, email, password_hash, email_verified_at, status, full_name, phone, version";

    private final JdbcTemplate jdbc;

    public CustomerAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static CustomerAccount map(ResultSet rs, int rowNum) throws SQLException {
        OffsetDateTime verified = rs.getObject("email_verified_at", OffsetDateTime.class);
        return new CustomerAccount(
            rs.getLong("id"),
            rs.getString("email"),
            rs.getString("password_hash"),
            verified == null ? null : verified.toInstant(),
            rs.getString("status"),
            rs.getString("full_name"),
            rs.getString("phone"),
            rs.getInt("version")
        );
    }

    public Optional<CustomerAccount> findByNormalizedEmail(String normalizedEmail) {
        List<CustomerAccount> rows = jdbc.query(
            "select " + COLUMNS + " from customer_accounts where normalized_email = ?",
            CustomerAccountRepository::map,
            normalizedEmail
        );
        return rows.stream().findFirst();
    }

    public Optional<CustomerAccount> findById(long id) {
        List<CustomerAccount> rows = jdbc.query(
            "select " + COLUMNS + " from customer_accounts where id = ?",
            CustomerAccountRepository::map,
            id
        );
        return rows.stream().findFirst();
    }

    /** Row lock used to serialize deletion and order-state checks of one account. */
    public Optional<CustomerAccount> lockById(long id) {
        List<CustomerAccount> rows = jdbc.query(
            "select " + COLUMNS + " from customer_accounts where id = ? for update",
            CustomerAccountRepository::map,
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

    /** Optimistic update; returns false when the caller's version is stale. */
    public boolean updateProfile(long accountId, int expectedVersion, String fullName, String phone) {
        return jdbc.update("""
            update customer_accounts
            set full_name = ?, phone = ?, version = version + 1, updated_at = now()
            where id = ? and version = ? and status = 'ACTIVE'
            """,
            fullName,
            phone,
            accountId,
            expectedVersion
        ) == 1;
    }

    /**
     * KVKK erasure of the account row: the email is replaced by a unique, random,
     * non-reversible placeholder so the original address can register again.
     */
    public void anonymize(long accountId, String placeholderEmail, String unusablePasswordHash) {
        jdbc.update("""
            update customer_accounts
            set email = ?, normalized_email = ?, password_hash = ?,
                full_name = null, phone = null, email_verified_at = null,
                status = 'DELETED', deleted_at = now(), version = version + 1, updated_at = now()
            where id = ?
            """,
            placeholderEmail,
            placeholderEmail,
            unusablePasswordHash,
            accountId
        );
    }
}
