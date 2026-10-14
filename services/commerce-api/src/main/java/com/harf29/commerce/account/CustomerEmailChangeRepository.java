package com.harf29.commerce.account;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Pending e-mail changes (V37). Tokens are only ever stored as hashes. */
@Repository
public class CustomerEmailChangeRepository {
    private static final String COLUMNS =
        "id, account_id, new_email, new_normalized_email, status, requested_at, expires_at, "
            + "old_email, old_normalized_email, undo_expires_at";

    private final JdbcTemplate jdbc;

    public CustomerEmailChangeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Latest request wins: older pending requests (and their links) stop working. */
    public int supersedePending(long accountId) {
        return jdbc.update("""
            update customer_email_changes
            set status = 'SUPERSEDED', resolved_at = now()
            where account_id = ? and status = 'PENDING'
            """, accountId);
    }

    public void insert(
        long accountId, String newEmail, String newNormalizedEmail,
        String confirmTokenHash, String cancelTokenHash, Instant expiresAt
    ) {
        jdbc.update("""
            insert into customer_email_changes(
                account_id, new_email, new_normalized_email, confirm_token_hash, cancel_token_hash, expires_at
            ) values (?, ?, ?, ?, ?, ?)
            """,
            accountId, newEmail, newNormalizedEmail, confirmTokenHash, cancelTokenHash,
            OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
    }

    /** Unlocked peek used to take the account lock before the change lock (same order as request()). */
    public Optional<Long> accountIdByConfirmHash(String hash) {
        return jdbc.query("select account_id from customer_email_changes where confirm_token_hash = ?",
            (rs, rowNum) -> rs.getLong("account_id"), hash).stream().findFirst();
    }

    /** Row-locked pending, unexpired change for a confirm token. */
    public Optional<EmailChange> lockPendingByConfirmHash(String hash) {
        return lockPending("confirm_token_hash", hash);
    }

    public Optional<EmailChange> lockPendingByCancelHash(String hash) {
        return lockPending("cancel_token_hash", hash);
    }

    private Optional<EmailChange> lockPending(String column, String hash) {
        List<EmailChange> rows = jdbc.query(
            "select " + COLUMNS + " from customer_email_changes where " + column
                + " = ? and status = 'PENDING' and expires_at > now() for update",
            CustomerEmailChangeRepository::map, hash);
        return rows.stream().findFirst();
    }

    public Optional<EmailChange> findPendingForAccount(long accountId) {
        return jdbc.query(
            "select " + COLUMNS + " from customer_email_changes where account_id = ? "
                + "and status = 'PENDING' and expires_at > now()",
            CustomerEmailChangeRepository::map, accountId).stream().findFirst();
    }

    /**
     * Marks a pending change confirmed and opens the undo window: the previous address and the HASH of
     * the one-time undo token are kept so the old address can reverse the change until {@code undoExpiresAt}.
     */
    public boolean confirm(
        long id, String oldEmail, String oldNormalizedEmail, String undoTokenHash, Instant undoExpiresAt
    ) {
        return jdbc.update("""
            update customer_email_changes
            set status = 'CONFIRMED', resolved_at = now(), old_email = ?, old_normalized_email = ?,
                undo_token_hash = ?, undo_expires_at = ?
            where id = ? and status = 'PENDING'
            """, oldEmail, oldNormalizedEmail, undoTokenHash,
            undoExpiresAt == null ? null : OffsetDateTime.ofInstant(undoExpiresAt, ZoneOffset.UTC), id) == 1;
    }

    /** Unlocked peek used to take the account lock before the change lock (same order as confirm()). */
    public Optional<Long> accountIdByUndoHash(String hash) {
        return jdbc.query("select account_id from customer_email_changes where undo_token_hash = ?",
            (rs, rowNum) -> rs.getLong("account_id"), hash).stream().findFirst();
    }

    /** Row-locked confirmed change whose undo window is still open and whose link was not used yet. */
    public Optional<EmailChange> lockUndoable(String hash) {
        return jdbc.query(
            "select " + COLUMNS + " from customer_email_changes where undo_token_hash = ? "
                + "and status = 'CONFIRMED' and undone_at is null and undo_expires_at > now() for update",
            CustomerEmailChangeRepository::map, hash).stream().findFirst();
    }

    /** Single use: the hash and the stored previous address are dropped together with the status change. */
    public boolean markUndone(long id) {
        return jdbc.update("""
            update customer_email_changes
            set status = 'UNDONE', undone_at = now(), undo_token_hash = null,
                old_email = null, old_normalized_email = null
            where id = ? and status = 'CONFIRMED' and undone_at is null
            """, id) == 1;
    }

    /** Restores the previous login address, but only while the account still carries the changed one. */
    public boolean revertAccount(long accountId, String currentNormalizedEmail, String email, String normalizedEmail) {
        return jdbc.update("""
            update customer_accounts
            set email = ?, normalized_email = ?, version = version + 1, updated_at = now()
            where id = ? and normalized_email = ?
            """, email, normalizedEmail, accountId, currentNormalizedEmail) == 1;
    }

    public boolean resolve(long id, String status) {
        return jdbc.update("""
            update customer_email_changes set status = ?, resolved_at = now()
            where id = ? and status = 'PENDING'
            """, status, id) == 1;
    }

    /** Swaps the login identity. The new address is proven by the confirm link, so it counts as verified. */
    public void applyToAccount(long accountId, String email, String normalizedEmail) {
        jdbc.update("""
            update customer_accounts
            set email = ?, normalized_email = ?, email_verified_at = coalesce(email_verified_at, now()),
                version = version + 1, updated_at = now()
            where id = ?
            """, email, normalizedEmail, accountId);
    }

    /** Queued but unsent notifications follow the account to its new address. */
    public int redirectQueuedNotifications(long accountId, String newEmail) {
        return jdbc.update("""
            update notification_outbox
            set recipient_email = ?, updated_at = now()
            where account_id = ? and status in ('PENDING', 'RETRY')
              and template_key not in ('EMAIL_CHANGE_NOTICE', 'EMAIL_CHANGED', 'EMAIL_CHANGE_UNDONE')
            """, newEmail, accountId);
    }

    public record EmailChange(
        long id, long accountId, String newEmail, String newNormalizedEmail,
        String status, Instant requestedAt, Instant expiresAt,
        String oldEmail, String oldNormalizedEmail, Instant undoExpiresAt
    ) {}

    private static EmailChange map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new EmailChange(
            rs.getLong("id"),
            rs.getLong("account_id"),
            rs.getString("new_email"),
            rs.getString("new_normalized_email"),
            rs.getString("status"),
            rs.getObject("requested_at", OffsetDateTime.class).toInstant(),
            rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
            rs.getString("old_email"),
            rs.getString("old_normalized_email"),
            rs.getObject("undo_expires_at", OffsetDateTime.class) == null
                ? null : rs.getObject("undo_expires_at", OffsetDateTime.class).toInstant()
        );
    }
}
