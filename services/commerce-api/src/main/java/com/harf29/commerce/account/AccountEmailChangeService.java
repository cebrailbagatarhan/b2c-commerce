package com.harf29.commerce.account;

import com.harf29.commerce.account.CustomerEmailChangeRepository.EmailChange;
import com.harf29.commerce.mail.MailAddresses;
import com.harf29.commerce.notification.NotificationService;
import com.harf29.commerce.operations.CustomerAccessEventRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 *       outstanding reset/verification links, redirects queued notifications and tells the old address.</li>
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
    public void confirm(String token, String currentSessionToken, String clientKey) {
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
        changes.resolve(change.id(), "CONFIRMED");

        // Links mailed to the old address, and sessions that proved the old identity, stop working.
        accountTokens.consumeAllPending(account.id(), "PASSWORD_RESET");
        accountTokens.consumeAllPending(account.id(), "VERIFY_EMAIL");
        if (currentSessionToken == null || currentSessionToken.isBlank()) {
            sessions.revokeAll(account.id());
        } else {
            sessions.revokeAllExcept(account.id(), tokens.sha256(currentSessionToken));
        }
        changes.redirectQueuedNotifications(account.id(), change.newEmail());
        notifications.enqueueEmailChanged(account.id(), oldEmail, MailAddresses.mask(change.newEmail()));
        accessEvents.record(account.id(), tokens.sha256(change.newNormalizedEmail()), "EMAIL_CHANGE_CONFIRMED", clientHash(clientKey));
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
    public record PendingView(String newEmailMasked, Instant requestedAt, Instant expiresAt) {}
}
