package com.harf29.commerce.staff;

import com.harf29.commerce.account.AccountRateLimitService;
import com.harf29.commerce.account.TokenCodec;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Staff second factor (TOTP, RFC 6238).
 *
 * <ul>
 *   <li>Enrolment: password re-entry, a secret shown once (as {@code otpauth://} URI for the QR code
 *       and as text), confirmed with a first valid code; only then it turns ACTIVE and 10 one-time
 *       recovery codes are returned once. The secret is stored AES-GCM encrypted.</li>
 *   <li>Sign-in: a correct password yields a short-lived ticket, <em>not</em> a session. The session is
 *       issued only after a valid TOTP (current step ±1) or an unused recovery code.</li>
 *   <li>Replay: every accepted step is recorded and a step is accepted only if it is newer than the
 *       last accepted one, so an observed code cannot be reused (also not the one that confirmed
 *       enrolment). Recovery codes burn atomically.</li>
 *   <li>Lockout: wrong codes count against the ticket and, per account and per client address,
 *       against the shared rate limiter; after the limit the account is blocked for the block window
 *       even for correct codes (the attacker already holds the password, so the code is all that is
 *       left to protect).</li>
 * </ul>
 * Nothing secret is logged or audited: audit metadata carries counts and flags only.
 */
@Service
public class StaffTwoFactorService {
    static final int WINDOW_STEPS = 1;
    static final int RECOVERY_CODE_COUNT = 10;
    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StaffTwoFactorService.class);
    static final String INVALID_CODE = "Doğrulama kodu hatalı veya süresi geçmiş.";

    private final StaffTwoFactorRepository repository;
    private final StaffTotpCipher cipher;
    private final StaffProperties properties;
    private final StaffRepository staff;
    private final StaffSessionRepository sessions;
    private final StaffAuditRepository audit;
    private final PasswordEncoder passwords;
    private final TokenCodec tokens;
    private final AccountRateLimitService rateLimits;
    private final TransactionTemplate tx;
    private final java.time.Clock clock;

    public StaffTwoFactorService(
        StaffTwoFactorRepository repository,
        StaffTotpCipher cipher,
        StaffProperties properties,
        StaffRepository staff,
        StaffSessionRepository sessions,
        StaffAuditRepository audit,
        PasswordEncoder passwords,
        TokenCodec tokens,
        AccountRateLimitService rateLimits,
        PlatformTransactionManager transactionManager
    ) {
        this.repository = repository;
        this.cipher = cipher;
        this.properties = properties;
        this.staff = staff;
        this.sessions = sessions;
        this.audit = audit;
        this.passwords = passwords;
        this.tokens = tokens;
        this.rateLimits = rateLimits;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = java.time.Clock.systemUTC();
    }

    // ---- state ----------------------------------------------------------------------------------

    public boolean requiredFor(Set<String> roles) {
        Set<String> required = properties.requiredRoleSet();
        for (String role : roles) if (required.contains(role)) return true;
        return false;
    }

    public boolean isEnabled(long staffId) {
        return repository.isActive(staffId);
    }

    /** True when the staff member must enrol before using anything else in the panel. */
    public boolean enrolmentRequired(long staffId, Set<String> roles) {
        return requiredFor(roles) && !repository.isActive(staffId);
    }

    public Set<Long> enabledAmong(java.util.Collection<Long> staffIds) {
        return repository.activeAmong(staffIds);
    }

    public Status status(StaffPrincipal principal) {
        var credential = repository.find(principal.staffId());
        boolean enabled = credential.map(StaffTwoFactorRepository.Credential::active).orElse(false);
        return new Status(
            cipher.available(),
            enabled,
            credential.isPresent() && !enabled,
            requiredFor(principal.roles()),
            enabled ? repository.unusedRecoveryCodes(principal.staffId()) : 0,
            enabled ? credential.orElseThrow().confirmedAt() : null
        );
    }

    // ---- enrolment ------------------------------------------------------------------------------

    public Enrolment startEnrolment(StaffPrincipal principal, String password) {
        requireAvailable();
        StaffRepository.StaffAccount account = reauthenticate(principal.staffId(), password);
        if (repository.isActive(account.id())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "İki adımlı doğrulama zaten açık. Yeniden kurmak için önce kapatın.");
        }
        byte[] secret = Totp.newSecret();
        if (!repository.upsertPending(account.id(), cipher.encrypt(account.id(), secret), cipher.fingerprint())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "İki adımlı doğrulama zaten açık. Yeniden kurmak için önce kapatın.");
        }
        return new Enrolment(
            Totp.base32(secret),
            Totp.otpauthUri(properties.getTwoFactorIssuer(), account.email(), secret),
            properties.getTwoFactorIssuer(),
            account.email()
        );
    }

    /** Confirms the pending secret with a first code; returns the one-time recovery codes. */
    public List<String> confirmEnrolment(StaffPrincipal principal, String currentToken, String code) {
        requireAvailable();
        long staffId = principal.staffId();
        rateLimits.consume("staff-2fa-enroll", Long.toString(staffId), properties.getTwoFactorMaxAttempts());
        List<String> codes = tx.execute(status -> {
            var credential = repository.lock(staffId)
                .filter(c -> "PENDING".equals(c.status()))
                .orElseThrow(() -> new IllegalArgumentException(
                    "Bekleyen bir kurulum yok. Kurulumu yeniden başlatın."));
            long step = Totp.matchingStep(secretOf(staffId, credential), normalizeDigits(code),
                Totp.stepAt(clock.instant().getEpochSecond()), WINDOW_STEPS);
            if (step < 0) return null;
            if (!repository.activate(staffId, step)) return null;
            List<String> fresh = newRecoveryCodes();
            repository.replaceRecoveryCodes(staffId, fresh.stream().map(this::hashRecovery).toList(), cipher.fingerprint());
            return fresh;
        });
        if (codes == null) throw new IllegalArgumentException(INVALID_CODE);
        rateLimits.clear("staff-2fa-enroll", Long.toString(staffId));
        int revoked = revokeOthers(staffId, currentToken);
        audit.record(staffId, "STAFF_2FA_ENABLED", "STAFF_ACCOUNT", Long.toString(staffId),
            Map.of("changed", List.of("twoFactor"), "recoveryCodes", RECOVERY_CODE_COUNT, "otherSessionsRevoked", revoked));
        return codes;
    }

    /** Replaces all recovery codes. Needs the password and a current authenticator code. */
    public List<String> regenerateRecoveryCodes(StaffPrincipal principal, String password, String code) {
        requireAvailable();
        long staffId = principal.staffId();
        reauthenticate(staffId, password);
        requireTotpOnly(code);
        if (verifyAndBurn(staffId, code) == Verification.INVALID) {
            throw new IllegalArgumentException(INVALID_CODE);
        }
        List<String> fresh = newRecoveryCodes();
        repository.replaceRecoveryCodes(staffId, fresh.stream().map(this::hashRecovery).toList(), cipher.fingerprint());
        audit.record(staffId, "STAFF_2FA_RECOVERY_REGENERATED", "STAFF_ACCOUNT", Long.toString(staffId),
            Map.of("changed", List.of("recoveryCodes"), "recoveryCodes", RECOVERY_CODE_COUNT));
        return fresh;
    }

    /** Turns the second factor off. Refused while one of the member's roles requires it. */
    public void disable(StaffPrincipal principal, String currentToken, String password, String code) {
        requireAvailable();
        long staffId = principal.staffId();
        reauthenticate(staffId, password);
        if (requiredFor(principal.roles())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Rolünüz için iki adımlı doğrulama zorunlu; kapatılamaz. Gerekirse bir yöneticiden sıfırlama isteyin.");
        }
        if (!repository.isActive(staffId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "İki adımlı doğrulama açık değil.");
        }
        if (verifyAndBurn(staffId, code) == Verification.INVALID) {
            throw new IllegalArgumentException(INVALID_CODE);
        }
        removeAll(staffId);
        int revoked = revokeOthers(staffId, currentToken);
        audit.record(staffId, "STAFF_2FA_DISABLED", "STAFF_ACCOUNT", Long.toString(staffId),
            Map.of("changed", List.of("twoFactor"), "otherSessionsRevoked", revoked));
    }

    /** Administrative reset (the member lost the device and the recovery codes). Revokes all sessions. */
    public boolean resetByAdmin(long actorId, long targetId, String approvalKey) {
        boolean[] existed = new boolean[1];
        int[] revoked = new int[1];
        tx.executeWithoutResult(status -> {
            existed[0] = repository.find(targetId).isPresent();
            removeAll(targetId);
            revoked[0] = sessions.revokeAll(targetId);
        });
        if (existed[0]) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("changed", List.of("twoFactor"));
            meta.put("sessionsRevoked", revoked[0]);
            if (approvalKey != null) meta.put("approval", approvalKey);
            audit.record(actorId, "STAFF_2FA_RESET", "STAFF_ACCOUNT", Long.toString(targetId), meta);
        }
        return existed[0];
    }

    /** Removes the second factor without an actor (operator bootstrap reset); caller audits. */
    public boolean removeForBootstrap(long staffId) {
        boolean[] existed = new boolean[1];
        tx.executeWithoutResult(status -> {
            existed[0] = repository.find(staffId).isPresent();
            removeAll(staffId);
        });
        return existed[0];
    }

    // ---- sign-in --------------------------------------------------------------------------------

    /** Issues the raw second-step ticket; only its hash is stored. */
    public String createChallenge(long staffId) {
        String raw = tokens.randomToken();
        repository.createChallenge(staffId, tokens.sha256(raw),
            OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(properties.getTwoFactorChallengeMinutes()));
        return raw;
    }

    public record Redeemed(long staffId, boolean recoveryCodeUsed, int recoveryCodesRemaining) {}

    public Redeemed redeem(String challenge, String code, String clientKey) {
        requireAvailable();
        if (challenge == null || challenge.length() < 32 || challenge.length() > 128) throw expired();
        int max = properties.getTwoFactorMaxAttempts();
        rateLimits.consume("staff-2fa-ip", clientKey == null ? "unknown" : clientKey, max * 4);
        String hash = tokens.sha256(challenge);
        StaffTwoFactorRepository.Challenge open = tx.execute(status -> repository.lockOpenChallenge(hash).orElse(null));
        if (open == null) throw expired();
        long staffId = open.staffId();
        rateLimits.consume("staff-2fa", Long.toString(staffId), max);

        Verification[] result = new Verification[1];
        tx.executeWithoutResult(status -> {
            // Re-lock: a concurrent submission of the same ticket must not pass twice.
            var locked = repository.lockOpenChallenge(hash);
            if (locked.isEmpty()) {
                result[0] = Verification.INVALID;
                return;
            }
            boolean active = staff.findById(staffId).filter(a -> "ACTIVE".equals(a.status())).isPresent();
            result[0] = active ? verifyAndBurnLocked(staffId, code) : Verification.INVALID;
            if (result[0] != Verification.INVALID) repository.consumeChallenge(locked.orElseThrow().id());
        });
        if (result[0] == Verification.INVALID) {
            int failures = repository.recordChallengeFailure(open.id());
            if (failures >= max) {
                repository.consumeChallenge(open.id());
                audit.record(staffId, "STAFF_2FA_LOCKOUT", "STAFF_ACCOUNT", Long.toString(staffId),
                    Map.of("failedAttempts", failures));
                throw new TwoFactorChallengeException("Çok fazla hatalı kod girdiniz. Parolanızla yeniden giriş yapın.");
            }
            throw new IllegalArgumentException(INVALID_CODE);
        }
        rateLimits.clear("staff-2fa", Long.toString(staffId));
        boolean recovery = result[0] == Verification.RECOVERY;
        int remaining = repository.unusedRecoveryCodes(staffId);
        if (recovery) {
            audit.record(staffId, "STAFF_2FA_RECOVERY_USED", "STAFF_ACCOUNT", Long.toString(staffId),
                Map.of("recoveryCodesRemaining", remaining));
        }
        return new Redeemed(staffId, recovery, remaining);
    }

    // ---- verification ---------------------------------------------------------------------------

    enum Verification { TOTP, RECOVERY, INVALID }

    /** Verification outside the sign-in ticket flow: counts against the account limiter. */
    private Verification verifyAndBurn(long staffId, String code) {
        rateLimits.consume("staff-2fa", Long.toString(staffId), properties.getTwoFactorMaxAttempts());
        Verification result = tx.execute(status -> verifyAndBurnLocked(staffId, code));
        if (result != Verification.INVALID) rateLimits.clear("staff-2fa", Long.toString(staffId));
        return result == null ? Verification.INVALID : result;
    }

    /** Must run in a transaction: serializes on the credential row so a step is accepted once. */
    private Verification verifyAndBurnLocked(long staffId, String code) {
        var credential = repository.lock(staffId).filter(StaffTwoFactorRepository.Credential::active).orElse(null);
        if (credential == null || code == null) return Verification.INVALID;
        String digits = normalizeDigits(code);
        if (digits.length() == Totp.DIGITS && digits.chars().allMatch(Character::isDigit)) {
            byte[] secret = secretOf(staffId, credential);
            long step = Totp.matchingStep(secret, digits, Totp.stepAt(clock.instant().getEpochSecond()), WINDOW_STEPS);
            if (step >= 0 && repository.consumeStep(staffId, step)) {
                rotateLazily(staffId, credential, secret);
                return Verification.TOTP;
            }
            return Verification.INVALID;
        }
        String recovery = normalizeRecovery(code);
        if (recovery.length() == 10 && repository.useRecoveryCode(staffId, cipher.recoveryCodeHashCandidates(recovery))) {
            rotateLazily(staffId, credential, null);
            return Verification.RECOVERY;
        }
        return Verification.INVALID;
    }

    /** Reads with the key the row was written with (current or a configured previous key); anything else fails closed. */
    private byte[] secretOf(long staffId, StaffTwoFactorRepository.Credential credential) {
        return cipher.decrypt(staffId, credential.secretCiphertext(), credential.keyFingerprint());
    }

    /**
     * Lazy key rotation: after a successful second step the secret is re-encrypted with the current
     * key. Best effort and inside the credential row lock; a failure must never block a valid sign-in.
     */
    private void rotateLazily(long staffId, StaffTwoFactorRepository.Credential credential, byte[] knownSecret) {
        if (cipher.isCurrent(credential.keyFingerprint())) return;
        try {
            byte[] secret = knownSecret != null ? knownSecret : secretOf(staffId, credential);
            repository.rekey(staffId, credential.keyFingerprint(), cipher.encrypt(staffId, secret), cipher.fingerprint());
        } catch (RuntimeException exception) {
            log.warn("Could not re-encrypt the second-factor secret of staff {} with the current key.", staffId);
        }
    }

    // ---- helpers --------------------------------------------------------------------------------

    private StaffRepository.StaffAccount reauthenticate(long staffId, String password) {
        rateLimits.consume("staff-2fa-reauth", Long.toString(staffId), properties.getTwoFactorMaxAttempts() * 2);
        StaffRepository.StaffAccount account = staff.findById(staffId)
            .filter(a -> "ACTIVE".equals(a.status()))
            .orElseThrow(() -> new StaffAuthenticationException("Oturum geçersiz."));
        if (password == null || !passwords.matches(password, account.passwordHash())) {
            throw new IllegalArgumentException("Mevcut parola hatalı.");
        }
        rateLimits.clear("staff-2fa-reauth", Long.toString(staffId));
        return account;
    }

    private void removeAll(long staffId) {
        repository.deleteChallenges(staffId);
        repository.deleteRecoveryCodes(staffId);
        repository.delete(staffId);
    }

    private int revokeOthers(long staffId, String currentToken) {
        return currentToken == null || currentToken.isBlank()
            ? sessions.revokeAll(staffId)
            : sessions.revokeAllExcept(staffId, tokens.sha256(currentToken));
    }

    private void requireAvailable() {
        if (!cipher.available()) throw new StaffTotpCipher.TwoFactorUnavailableException();
    }

    private static void requireTotpOnly(String code) {
        String digits = normalizeDigits(code);
        if (digits.length() != Totp.DIGITS || !digits.chars().allMatch(Character::isDigit)) {
            throw new IllegalArgumentException("Doğrulama uygulamasındaki 6 haneli kodu girin.");
        }
    }

    private List<String> newRecoveryCodes() {
        List<String> codes = new ArrayList<>(RECOVERY_CODE_COUNT);
        while (codes.size() < RECOVERY_CODE_COUNT) {
            StringBuilder raw = new StringBuilder(10);
            for (int i = 0; i < 10; i++) raw.append(RECOVERY_ALPHABET.charAt(RANDOM.nextInt(RECOVERY_ALPHABET.length())));
            String code = raw.substring(0, 5) + "-" + raw.substring(5);
            if (!codes.contains(code)) codes.add(code);
        }
        return codes;
    }

    private String hashRecovery(String code) {
        return cipher.hashRecoveryCode(normalizeRecovery(code));
    }

    static String normalizeDigits(String code) {
        return code == null ? "" : code.replace(" ", "").replace("-", "").trim();
    }

    static String normalizeRecovery(String code) {
        return code == null ? "" : code.replace(" ", "").replace("-", "").trim().toUpperCase(Locale.ROOT);
    }

    private static TwoFactorChallengeException expired() {
        return new TwoFactorChallengeException("Doğrulama süresi doldu. Parolanızla yeniden giriş yapın.");
    }

    /** The sign-in ticket is unknown, used, expired or exhausted: start again with the password (HTTP 410). */
    public static class TwoFactorChallengeException extends RuntimeException {
        public TwoFactorChallengeException(String message) {
            super(message);
        }
    }

    public record Status(
        boolean available, boolean enabled, boolean pendingEnrolment, boolean required,
        int recoveryCodesRemaining, OffsetDateTime enabledAt
    ) {}

    public record Enrolment(String secret, String otpauthUri, String issuer, String account) {}
}
