package com.harf29.commerce.account;

import com.harf29.commerce.account.CustomerEmailChangeRepository.EmailChange;
import com.harf29.commerce.mail.MailAddresses;
import com.harf29.commerce.notification.NotificationService;
import com.harf29.commerce.operations.CustomerAccessEventRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Login e-mail change with re-verification.
 *
 * <ul>
 *   <li>Request: current password + new address, rate limited per account and client. The answer is
 *       the same whether or not the address belongs to someone else; for a taken address a pending
 *       row still exists (so status endpoints look identical) but no link is ever sent and confirming
 *       it is impossible.</li>
 *   <li>One pending change per account; a newer request supersedes the older one (latest wins).</li>
 *   <li>The confirm link goes to the NEW address, a cancel link to the OLD one.</li>
 *   <li>Confirm swaps the login e-mail on the same account id, revokes the other sessions and
 *       outstanding reset/verification links, redirects queued notifications and tells the old address,
 *       together with a one-time undo link valid for {@code account.email-change-undo-hours}.</li>
 *   <li>Undo (old address, single use) restores the previous e-mail, revokes every session, invalidates the password
 *       (sign-in impossible until the mailed reset link is used) and mails a password-reset link.</li>
 * </ul>
 * Raw addresses are never logged; access events carry SHA-256 hashes only.
 */
@Service
public class AccountEmailChangeService {
    static final String GENERIC_INVALID = "Bağlantı geçersiz, kullanılmış veya süresi dolmuş.";

    private final CustomerAccountRepository accounts;
    private final CustomerSessionRepository sessions;
    private final CustomerEmailChangeRepository changes;
    private final AccountTokenRepository accountTokens;
    private final AccountRateLimitService rateLimits;
    private final PasswordEncoder passwords;
    private final TokenCodec tokens;
    private final AccountProperties properties;
    private final NotificationService notifications;
    private final CustomerAccessEventRepository accessEvents;

    public AccountEmailChangeService(
        CustomerAccountRepository accounts,
        CustomerSessionRepository sessions,
        CustomerEmailChangeRepository changes,
        AccountTokenRepository accountTokens,
        AccountRateLimitService rateLimits,
        PasswordEncoder passwords,
        TokenCodec tokens,
        AccountProperties properties,
        NotificationService notifications,
        CustomerAccessEventRepository accessEvents
    ) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.changes = changes;
        this.accountTokens = accountTokens;
        this.rateLimits = rateLimits;
        this.passwords = passwords;
        this.tokens = tokens;
        this.properties = properties;
        this.notifications = notifications;
        this.accessEvents = accessEvents;
    }

    @Transactional
    public RequestResult request(long accountId, String currentPassword, String newEmail, String clientKey) {
        // Every attempt counts, wrong password included; nothing is cleared on success.
        rateLimits.consume("email-change", "acct:" + accountId, properties.getEmailChangeMaxAttempts());
        rateLimits.consume("email-change-ip", clientKey, properties.getEmailChangeMaxAttempts() * 4);

        CustomerAccount account = accounts.lockById(accountId)
            .filter(found -> "ACTIVE".equals(found.status()))
            .orElseThrow(() -> new AccountAuthenticationException("Invalid session."));
        if (currentPassword == null || !passwords.matches(currentPassword, account.passwordHash())) {
            throw new AccountReauthenticationException("Mevcut parola hatalı.");
        }
        if (!account.verified()) {
            throw new AccountConflictException("E-posta adresini değiştirmek için önce mevcut adresini doğrulamalısın.");
        }
        String normalized = AccountValidation.normalizedEmail(newEmail);
        if (properties.isPreviewMode() && !normalized.endsWith("@example.test")) {
            throw new IllegalArgumentException("Preview accounts must use @example.test.");
        }
        if (normalized.equals(account.email().trim().toLowerCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException("Yeni adres mevcut adresinle aynı.");
        }

        boolean taken = accounts.findByNormalizedEmail(normalized).isPresent();
        String confirmToken = tokens.randomToken();
        String cancelToken = tokens.randomToken();
        Instant expiresAt = Instant.now().plus(properties.getEmailChangeTtlMinutes(), ChronoUnit.MINUTES);

        changes.supersedePending(accountId);
        changes.insert(accountId, normalized, normalized, tokens.sha256(confirmToken), tokens.sha256(cancelToken), expiresAt);

        boolean expose = properties.isExposeTestTokens();
        if (!expose) {
            if (!taken) notifications.enqueueEmailChangeConfirm(accountId, normalized, confirmToken);
            notifications.enqueueEmailChangeNotice(accountId, account.email(), cancelToken, MailAddresses.mask(normalized));
        }
        accessEvents.record(accountId, tokens.sha256(account.email()), "EMAIL_CHANGE_REQUESTED", clientHash(clientKey));
        return new RequestResult(
            true,
            expiresAt,
            expose && !taken ? confirmToken : null,
            expose ? cancelToken : null
        );
    }

    public Optional<PendingView> pending(long accountId) {
        return changes.findPendingForAccount(accountId)
            .map(change -> new PendingView(MailAddresses.mask(change.newEmail()), change.requestedAt(), change.expiresAt()));
    }

    /**
     * Applies a confirmed change. The caller may be anonymous (link opened on another device); a
     * session cookie of the same account is kept, every other session is revoked.
     */
    @Transactional
    public ConfirmResult confirm(String token, String currentSessionToken, String clientKey) {
        rateLimits.consume("email-change-confirm-ip", clientKey, properties.getEmailChangeMaxAttempts() * 8);
        String hash = tokens.sha256(requireToken(token));
        // Account lock first, then the change row: the same order request() uses, so they cannot deadlock.
        long accountId = changes.accountIdByConfirmHash(hash)
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        CustomerAccount account = accounts.lockById(accountId)
            .filter(found -> "ACTIVE".equals(found.status()))
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        EmailChange change = changes.lockPendingByConfirmHash(hash)
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        String oldEmail = account.email();

        Optional<CustomerAccount> owner = accounts.findByNormalizedEmail(change.newNormalizedEmail());
        if (owner.isPresent() && owner.orElseThrow().id() != account.id()) {
            // Someone registered this address after the request (or it was a decoy for a taken address).
            changes.resolve(change.id(), "CANCELLED");
            throw new IllegalArgumentException(GENERIC_INVALID);
        }
        try {
            changes.applyToAccount(account.id(), change.newEmail(), change.newNormalizedEmail());
        } catch (DuplicateKeyException exception) {
            throw new IllegalArgumentException(GENERIC_INVALID);
        }
        // The old address may reverse this for a limited time with a one-time link (hash only is stored).
        long undoHours = properties.getEmailChangeUndoHours();
        String undoToken = undoHours > 0 ? tokens.randomToken() : null;
        Instant undoExpiresAt = undoHours > 0 ? Instant.now().plus(undoHours, ChronoUnit.HOURS) : null;
        changes.confirm(change.id(), oldEmail, account.email().trim().toLowerCase(Locale.ROOT),
            undoToken == null ? null : tokens.sha256(undoToken), undoExpiresAt);

        // Links mailed to the old address, and sessions that proved the old identity, stop working.
        accountTokens.consumeAllPending(account.id(), "PASSWORD_RESET");
        accountTokens.consumeAllPending(account.id(), "VERIFY_EMAIL");
        if (currentSessionToken == null || currentSessionToken.isBlank()) {
            sessions.revokeAll(account.id());
        } else {
            sessions.revokeAllExcept(account.id(), tokens.sha256(currentSessionToken));
        }
        changes.redirectQueuedNotifications(account.id(), change.newEmail());
        notifications.enqueueEmailChanged(
            account.id(), oldEmail, MailAddresses.mask(change.newEmail()), undoToken, undoHours);
        accessEvents.record(account.id(), tokens.sha256(change.newNormalizedEmail()), "EMAIL_CHANGE_CONFIRMED", clientHash(clientKey));
        return new ConfirmResult(properties.isExposeTestTokens() ? undoToken : null);
    }

    /**
     * Undo link from the OLD address (anonymous, single use, limited window). Restores the previous
     * login e-mail on the same account id, signs every session out, invalidates the current password (the
     * account cannot sign in until the mailed reset completes), kills outstanding reset/verification
     * links and mails a fresh password-reset link to the restored address: whoever changed the address
     * may also know the password. A request that is still pending is superseded.
     */
    @Transactional
    public UndoResult undo(String token, String clientKey) {
        rateLimits.consume("email-change-undo-ip", clientKey, properties.getEmailChangeMaxAttempts() * 8);
        String hash = tokens.sha256(requireToken(token));
        // Same lock order as request()/confirm(): account first, then the change row.
        long accountId = changes.accountIdByUndoHash(hash)
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        CustomerAccount account = accounts.lockById(accountId)
            .filter(found -> "ACTIVE".equals(found.status()))
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        EmailChange change = changes.lockUndoable(hash)
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        String currentNormalized = account.email().trim().toLowerCase(Locale.ROOT);
        if (change.oldEmail() == null || change.oldNormalizedEmail() == null
            || !currentNormalized.equals(change.newNormalizedEmail())) {
            // The address was changed again since; this link no longer describes the current state.
            throw new IllegalArgumentException(GENERIC_INVALID);
        }
        Optional<CustomerAccount> owner = accounts.findByNormalizedEmail(change.oldNormalizedEmail());
        if (owner.isPresent() && owner.orElseThrow().id() != account.id()) {
            // Someone registered the freed address in the meantime; it cannot be given back.
            throw new IllegalArgumentException(GENERIC_INVALID);
        }
        try {
            if (!changes.revertAccount(account.id(), currentNormalized, change.oldEmail(), change.oldNormalizedEmail())) {
                throw new IllegalArgumentException(GENERIC_INVALID);
            }
        } catch (DuplicateKeyException exception) {
            throw new IllegalArgumentException(GENERIC_INVALID);
        }
        String restoredEmail = change.oldEmail();
        String restoredNormalized = change.oldNormalizedEmail();
        changes.markUndone(change.id());
        changes.supersedePending(account.id());

        sessions.revokeAll(account.id());
        // An undo implies possible takeover: the current password may be known to someone else, so it
        // is replaced by a random, never-disclosed hash. Only the mailed reset link can set a new one.
        accounts.updatePassword(account.id(), passwords.encode(tokens.randomToken()));
        accountTokens.consumeAllPending(account.id(), "PASSWORD_RESET");
        accountTokens.consumeAllPending(account.id(), "VERIFY_EMAIL");
        changes.redirectQueuedNotifications(account.id(), restoredEmail);

        String resetToken = tokens.randomToken();
        accountTokens.create(account.id(), "PASSWORD_RESET", tokens.sha256(resetToken),
            Instant.now().plus(Math.max(properties.getPasswordResetTtlMinutes(), 60), ChronoUnit.MINUTES));
        notifications.enqueueEmailChangeUndone(account.id(), restoredEmail, resetToken);
        accessEvents.record(account.id(), tokens.sha256(restoredNormalized), "EMAIL_CHANGE_UNDONE", clientHash(clientKey));
        return new UndoResult(properties.isExposeTestTokens() ? resetToken : null);
    }

    /** Cancel link from the OLD address (anonymous): invalidates the pending change. */
    @Transactional
    public void cancelByToken(String token, String clientKey) {
        rateLimits.consume("email-change-confirm-ip", clientKey, properties.getEmailChangeMaxAttempts() * 8);
        EmailChange change = changes.lockPendingByCancelHash(tokens.sha256(requireToken(token)))
            .orElseThrow(() -> new IllegalArgumentException(GENERIC_INVALID));
        changes.resolve(change.id(), "CANCELLED");
        accessEvents.record(change.accountId(), tokens.sha256(change.newNormalizedEmail()), "EMAIL_CHANGE_CANCELLED", clientHash(clientKey));
    }

    /** Cancel from the logged-in account page. Idempotent. */
    @Transactional
    public void cancelPending(long accountId, String clientKey) {
        Optional<EmailChange> change = changes.findPendingForAccount(accountId);
        if (change.isEmpty()) return;
        changes.resolve(change.orElseThrow().id(), "CANCELLED");
        accessEvents.record(accountId, tokens.sha256(accounts.findById(accountId).orElseThrow().email()),
            "EMAIL_CHANGE_CANCELLED", clientHash(clientKey));
    }

    private String requireToken(String token) {
        if (token == null || token.length() < 32 || token.length() > 128) {
            throw new IllegalArgumentException(GENERIC_INVALID);
        }
        return token;
    }

    private String clientHash(String clientKey) {
        return tokens.sha256(clientKey == null || clientKey.isBlank() ? "unknown" : clientKey);
    }

    public record RequestResult(boolean accepted, Instant expiresAt, String testConfirmToken, String testCancelToken) {}
    /** {@code testUndoToken} is only filled when test tokens are exposed (never in production). */
    public record ConfirmResult(String testUndoToken) {}
    public record UndoResult(String testResetToken) {}
    public record PendingView(String newEmailMasked, Instant requestedAt, Instant expiresAt) {}
}
