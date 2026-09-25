package com.harf29.commerce.account;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerSessionRepository {
    private final JdbcTemplate jdbc;

    public CustomerSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void create(long accountId, String tokenHash, Instant expiresAt) {
        jdbc.update("""
            insert into customer_sessions(account_id, token_hash, expires_at)
            values (?, ?, ?)
            """,
            accountId,
            tokenHash,
            OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC)
        );
    }

    public Optional<CustomerPrincipal> authenticate(String tokenHash) {
        List<CustomerPrincipal> rows = jdbc.query("""
            select a.id, a.email
            from customer_sessions s
            join customer_accounts a on a.id = s.account_id
            where s.token_hash = ?
              and s.revoked_at is null
              and s.expires_at > now()
              and a.status = 'ACTIVE'
              and a.email_verified_at is not null
            """,
            (rs, rowNum) -> new CustomerPrincipal(rs.getLong("id"), rs.getString("email")),
            tokenHash
        );
        if (!rows.isEmpty()) {
            jdbc.update("""
                update customer_sessions
                set last_seen_at = now()
                where token_hash = ?
                  and last_seen_at < now() - interval '5 minutes'
                """,
                tokenHash
            );
        }
        return rows.stream().findFirst();
    }

    public void revoke(String tokenHash) {
        jdbc.update("""
            update customer_sessions
            set revoked_at = coalesce(revoked_at, now())
            where token_hash = ?
            """,
            tokenHash
        );
    }

    public void revokeAll(long accountId) {
        jdbc.update("""
            update customer_sessions
            set revoked_at = coalesce(revoked_at, now())
            where account_id = ? and revoked_at is null
            """,
            accountId
        );
    }
}
