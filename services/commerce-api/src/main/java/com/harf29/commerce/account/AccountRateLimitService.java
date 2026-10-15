package com.harf29.commerce.account;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AccountRateLimitService {
    private final JdbcTemplate jdbc;
    private final TokenCodec tokens;
    private final AccountProperties properties;
    private final TransactionTemplate attemptsTransaction;

    public AccountRateLimitService(JdbcTemplate jdbc, TokenCodec tokens, AccountProperties properties,
                                   PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.properties = properties;
        this.attemptsTransaction = new TransactionTemplate(transactionManager);
        this.attemptsTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void consume(String scope, String subject, int maxAttempts) {
        // Commit the attempt even if registration/reset rolls back afterwards.
        boolean blocked = Boolean.TRUE.equals(attemptsTransaction.execute(status ->
            recordAttempt(scope, subject, maxAttempts)
        ));
        if (blocked) throw new AccountRateLimitException(retryAfterSeconds(scope, subject));
    }

    /**
     * Counts an attempt and reports whether it is still allowed; never throws. For silent limits
     * (e.g. a notice e-mail that must not change the HTTP response).
     */
    public boolean tryConsume(String scope, String subject, int maxAttempts) {
        return !Boolean.TRUE.equals(attemptsTransaction.execute(status ->
            recordAttempt(scope, subject, maxAttempts)
        ));
    }

    /** Throws when the subject is currently blocked, without counting a new attempt. */
    public void assertNotBlocked(String scope, String subject) {
        long retryAfter = retryAfterSeconds(scope, subject);
        if (retryAfter > 0) throw new AccountRateLimitException(retryAfter);
    }

    /** Seconds until the block on this subject is lifted, or 0 when it is not blocked. */
    public long retryAfterSeconds(String scope, String subject) {
        Long seconds = jdbc.query("""
            select ceil(extract(epoch from (blocked_until - now())))::bigint as seconds
            from customer_auth_rate_limits
            where scope_key = ? and blocked_until > now()
            """,
            (rs, rowNum) -> rs.getLong("seconds"),
            tokens.sha256(scope + ":" + subject)
        ).stream().findFirst().orElse(0L);
        return seconds;
    }

    private boolean recordAttempt(String scope, String subject, int maxAttempts) {
        String key = tokens.sha256(scope + ":" + subject);
        jdbc.update("""
            insert into customer_auth_rate_limits(scope_key)
            values (?)
            on conflict (scope_key) do nothing
            """,
            key
        );

        Row row = jdbc.query("""
            select attempts, window_started_at, blocked_until
            from customer_auth_rate_limits
            where scope_key = ?
            for update
            """,
            (rs, rowNum) -> new Row(
                rs.getInt("attempts"),
                rs.getObject("window_started_at", OffsetDateTime.class),
                rs.getObject("blocked_until", OffsetDateTime.class)
            ),
            key
        ).getFirst();

        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        if (row.blockedUntil() != null && row.blockedUntil().isAfter(now)) {
            return true;
        }

        Duration window = Duration.ofMinutes(Math.max(1, properties.getRateWindowMinutes()));
        boolean expired = row.windowStartedAt().plus(window).isBefore(now);
        int attempts = expired ? 1 : row.attempts() + 1;
        OffsetDateTime windowStarted = expired ? now : row.windowStartedAt();

        if (attempts > Math.max(1, maxAttempts)) {
            OffsetDateTime blockedUntil = now.plusMinutes(Math.max(1, properties.getRateBlockMinutes()));
            jdbc.update("""
                update customer_auth_rate_limits
                set attempts = ?, window_started_at = ?, blocked_until = ?, updated_at = now()
                where scope_key = ?
                """,
                attempts,
                windowStarted,
                blockedUntil,
                key
            );
            return true;
        }

        jdbc.update("""
            update customer_auth_rate_limits
            set attempts = ?, window_started_at = ?, blocked_until = null, updated_at = now()
            where scope_key = ?
            """,
            attempts,
            windowStarted,
            key
        );
        return false;
    }

    public void clear(String scope, String subject) {
        jdbc.update(
            "delete from customer_auth_rate_limits where scope_key = ?",
            tokens.sha256(scope + ":" + subject)
        );
    }

    private record Row(int attempts, OffsetDateTime windowStartedAt, OffsetDateTime blockedUntil) {}
}
