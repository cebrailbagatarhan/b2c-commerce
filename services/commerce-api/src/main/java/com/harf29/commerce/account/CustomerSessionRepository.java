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

    public void create(long accountId, String tokenHash, Instant expiresAt, String userAgentSummary) {
        jdbc.update("""
            insert into customer_sessions(account_id, token_hash, expires_at, user_agent_summary)
            values (?, ?, ?, ?)
            """,
            accountId,
            tokenHash,
            OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC),
            userAgentSummary
        );
    }

    public List<SessionRow> listActive(long accountId, String currentTokenHash) {
        return jdbc.query("""
            select id, created_at, last_seen_at, expires_at, user_agent_summary,
                   (token_hash = ?) as current
            from customer_sessions
            where account_id = ? and revoked_at is null and expires_at > now()
            order by last_seen_at desc, id desc
            """,
            (rs, rowNum) -> new SessionRow(
                rs.getLong("id"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("last_seen_at", OffsetDateTime.class).toInstant(),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                rs.getString("user_agent_summary"),
                rs.getBoolean("current")
            ),
            currentTokenHash == null ? "" : currentTokenHash,
            accountId
        );
    }

    public Optional<Long> findActiveId(long accountId, String tokenHash) {
        return jdbc.query("""
            select id from customer_sessions
            where account_id = ? and token_hash = ? and revoked_at is null and expires_at > now()
            """,
            (rs, rowNum) -> rs.getLong("id"),
            accountId,
            tokenHash
        ).stream().findFirst();
    }

    /** Ownership is part of the predicate: another account's session id never matches. */
    public boolean revokeOwned(long accountId, long sessionId) {
        return jdbc.update("""
            update customer_sessions
            set revoked_at = now()
            where id = ? and account_id = ? and revoked_at is null and expires_at > now()
            """,
            sessionId,
            accountId
        ) == 1;
    }

    public int revokeAllExcept(long accountId, String keepTokenHash) {
        return jdbc.update("""
            update customer_sessions
            set revoked_at = now()
            where account_id = ? and revoked_at is null and token_hash <> ?
            """,
            accountId,
            keepTokenHash
        );
    }

    public record SessionRow(
        long id,
        Instant createdAt,
        Instant lastSeenAt,
        Instant expiresAt,
        String device,
        boolean current
    ) {}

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
