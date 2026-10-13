package com.harf29.commerce.account;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccountTokenRepository {
    private final JdbcTemplate jdbc;

    public AccountTokenRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void create(long accountId, String purpose, String tokenHash, Instant expiresAt) {
        jdbc.update("""
            update customer_account_tokens
            set consumed_at = coalesce(consumed_at, now())
            where account_id = ? and purpose = ? and consumed_at is null
            """,
            accountId,
            purpose
        );
        jdbc.update("""
            insert into customer_account_tokens(account_id, purpose, token_hash, expires_at)
            values (?, ?, ?, ?)
            """,
            accountId,
            purpose,
            tokenHash,
            OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC)
        );
    }

    /** Invalidates every still-pending token of a purpose (e.g. reset links after a password change). */
    public int consumeAllPending(long accountId, String purpose) {
        return jdbc.update("""
            update customer_account_tokens
            set consumed_at = now()
            where account_id = ? and purpose = ? and consumed_at is null
            """,
            accountId,
            purpose
        );
    }

    @Transactional
    public Optional<Long> consume(String purpose, String tokenHash) {
        List<Long> ids = jdbc.query("""
            select id
            from customer_account_tokens
            where purpose = ?
              and token_hash = ?
              and consumed_at is null
              and expires_at > now()
            for update
            """,
            (rs, rowNum) -> rs.getLong("id"),
            purpose,
            tokenHash
        );
        if (ids.isEmpty()) return Optional.empty();

        Long tokenId = ids.getFirst();
        Long accountId = jdbc.queryForObject(
            "select account_id from customer_account_tokens where id = ?",
            Long.class,
            tokenId
        );
        int updated = jdbc.update("""
            update customer_account_tokens
            set consumed_at = now()
            where id = ? and consumed_at is null
            """,
            tokenId
        );
        return updated == 1 ? Optional.of(accountId) : Optional.empty();
    }
}
