package com.harf29.commerce.staff;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StaffTwoFactorRepository {
    private final JdbcTemplate jdbc;

    public StaffTwoFactorRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Credential(
        long staffId, byte[] secretCiphertext, String keyFingerprint, String status,
        Long lastUsedStep, OffsetDateTime confirmedAt
    ) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    public Optional<Credential> find(long staffId) {
        return jdbc.query("""
            select staff_account_id, secret_ciphertext, key_fingerprint, status, last_used_step, confirmed_at
            from staff_totp_credentials where staff_account_id = ?
            """, (rs, n) -> new Credential(
                rs.getLong("staff_account_id"), rs.getBytes("secret_ciphertext"), rs.getString("key_fingerprint"),
                rs.getString("status"), (Long) rs.getObject("last_used_step"),
                rs.getObject("confirmed_at", OffsetDateTime.class)),
            staffId).stream().findFirst();
    }

    /** Locks the credential row so concurrent code submissions are serialized. */
    public Optional<Credential> lock(long staffId) {
        return jdbc.query("""
            select staff_account_id, secret_ciphertext, key_fingerprint, status, last_used_step, confirmed_at
            from staff_totp_credentials where staff_account_id = ? for update
            """, (rs, n) -> new Credential(
                rs.getLong("staff_account_id"), rs.getBytes("secret_ciphertext"), rs.getString("key_fingerprint"),
                rs.getString("status"), (Long) rs.getObject("last_used_step"),
                rs.getObject("confirmed_at", OffsetDateTime.class)),
            staffId).stream().findFirst();
    }

    public boolean isActive(long staffId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from staff_totp_credentials where staff_account_id = ? and status = 'ACTIVE')",
            Boolean.class, staffId));
    }

    public Set<Long> activeAmong(Collection<Long> staffIds) {
        if (staffIds.isEmpty()) return Set.of();
        Long[] ids = staffIds.toArray(new Long[0]);
        List<Long> found = jdbc.query("""
            select staff_account_id from staff_totp_credentials
            where status = 'ACTIVE' and staff_account_id = any (?)
            """, (rs, n) -> rs.getLong(1), (Object) ids);
        return new HashSet<>(found);
    }

    /** Starts (or restarts) an enrolment. Refuses to touch an ACTIVE credential; returns false then. */
    public boolean upsertPending(long staffId, byte[] ciphertext, String fingerprint) {
        return jdbc.update("""
            insert into staff_totp_credentials(staff_account_id, secret_ciphertext, key_fingerprint, status)
            values (?, ?, ?, 'PENDING')
            on conflict (staff_account_id) do update
               set secret_ciphertext = excluded.secret_ciphertext,
                   key_fingerprint = excluded.key_fingerprint,
                   last_used_step = null,
                   created_at = now(), updated_at = now()
             where staff_totp_credentials.status = 'PENDING'
            """, staffId, ciphertext, fingerprint) == 1;
    }

    public boolean activate(long staffId, long step) {
        return jdbc.update("""
            update staff_totp_credentials
               set status = 'ACTIVE', confirmed_at = now(), last_used_step = ?, updated_at = now()
             where staff_account_id = ? and status = 'PENDING'
            """, step, staffId) == 1;
    }

    /** Records the step of an accepted code; false when that step (or a later one) was already used. */
    public boolean consumeStep(long staffId, long step) {
        return jdbc.update("""
            update staff_totp_credentials
               set last_used_step = ?, updated_at = now()
             where staff_account_id = ? and status = 'ACTIVE'
               and (last_used_step is null or last_used_step < ?)
            """, step, staffId, step) == 1;
    }

    // ---- key rotation ---------------------------------------------------------------------------

    /** Accounts whose secret is not encrypted with the given (current) key, oldest first. */
    public List<Long> staffIdsNotOnKey(String currentFingerprint) {
        return jdbc.query("""
            select staff_account_id from staff_totp_credentials
             where key_fingerprint <> ? order by staff_account_id
            """, (rs, n) -> rs.getLong(1), currentFingerprint);
    }

    public int countCredentials() {
        Integer count = jdbc.queryForObject("select count(*) from staff_totp_credentials", Integer.class);
        return count == null ? 0 : count;
    }

    /** Replaces the ciphertext only if the row still carries the fingerprint the caller decrypted with. */
    public boolean rekey(long staffId, String expectedFingerprint, byte[] ciphertext, String newFingerprint) {
        return jdbc.update("""
            update staff_totp_credentials
               set secret_ciphertext = ?, key_fingerprint = ?, updated_at = now()
             where staff_account_id = ? and key_fingerprint = ?
            """, ciphertext, newFingerprint, staffId, expectedFingerprint) == 1;
    }

    /** Accounts holding unused recovery codes hashed under an unknown or older key. */
    public int accountsWithRecoveryCodesNotOnKey(String currentFingerprint) {
        Integer count = jdbc.queryForObject("""
            select count(distinct staff_account_id) from staff_recovery_codes
             where used_at is null
               and (hash_key_fingerprint is null or hash_key_fingerprint <> ?)
            """, Integer.class, currentFingerprint);
        return count == null ? 0 : count;
    }

    public boolean delete(long staffId) {
        return jdbc.update("delete from staff_totp_credentials where staff_account_id = ?", staffId) > 0;
    }

    // ---- recovery codes -------------------------------------------------------------------------

    public void replaceRecoveryCodes(long staffId, List<String> hashes, String hashKeyFingerprint) {
        jdbc.update("delete from staff_recovery_codes where staff_account_id = ?", staffId);
        for (String hash : hashes) {
            jdbc.update("insert into staff_recovery_codes(staff_account_id, code_hash, hash_key_fingerprint) values (?, ?, ?)",
                staffId, hash, hashKeyFingerprint);
        }
    }

    public void deleteRecoveryCodes(long staffId) {
        jdbc.update("delete from staff_recovery_codes where staff_account_id = ?", staffId);
    }

    /**
     * Burns an unused code whose hash is any of the candidates (the same code hashed under the current
     * and each previous key); true only for the single caller that wins the update.
     */
    public boolean useRecoveryCode(long staffId, List<String> candidateHashes) {
        return jdbc.update("""
            update staff_recovery_codes set used_at = now()
             where staff_account_id = ? and code_hash = any (?) and used_at is null
            """, staffId, (Object) candidateHashes.toArray(new String[0])) == 1;
    }

    public int unusedRecoveryCodes(long staffId) {
        Integer count = jdbc.queryForObject(
            "select count(*) from staff_recovery_codes where staff_account_id = ? and used_at is null",
            Integer.class, staffId);
        return count == null ? 0 : count;
    }

    // ---- sign-in challenges ---------------------------------------------------------------------

    public record Challenge(long id, long staffId, int failedAttempts) {}

    public void createChallenge(long staffId, String tokenHash, OffsetDateTime expiresAt) {
        jdbc.update("delete from staff_login_challenges where expires_at < now() or consumed_at is not null");
        // One open ticket per account: a fresh password entry replaces the previous one.
        jdbc.update("delete from staff_login_challenges where staff_account_id = ?", staffId);
        jdbc.update("""
            insert into staff_login_challenges(staff_account_id, token_hash, expires_at) values (?, ?, ?)
            """, staffId, tokenHash, expiresAt);
    }

    public Optional<Challenge> lockOpenChallenge(String tokenHash) {
        return jdbc.query("""
            select id, staff_account_id, failed_attempts from staff_login_challenges
             where token_hash = ? and consumed_at is null and expires_at > now()
             for update
            """, (rs, n) -> new Challenge(rs.getLong("id"), rs.getLong("staff_account_id"), rs.getInt("failed_attempts")),
            tokenHash).stream().findFirst();
    }

    public int recordChallengeFailure(long challengeId) {
        Integer attempts = jdbc.queryForObject("""
            update staff_login_challenges set failed_attempts = failed_attempts + 1
             where id = ? returning failed_attempts
            """, Integer.class, challengeId);
        return attempts == null ? 0 : attempts;
    }

    public void consumeChallenge(long challengeId) {
        jdbc.update("update staff_login_challenges set consumed_at = now() where id = ?", challengeId);
    }

    public void deleteChallenges(long staffId) {
        jdbc.update("delete from staff_login_challenges where staff_account_id = ?", staffId);
    }
}
