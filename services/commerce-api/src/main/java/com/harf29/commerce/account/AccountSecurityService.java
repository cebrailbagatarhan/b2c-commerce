package com.harf29.commerce.account;

import com.harf29.commerce.account.AccountService.PublicAccount;
import com.harf29.commerce.account.CustomerSessionRepository.SessionRow;
import com.harf29.commerce.notification.NotificationService;
import com.harf29.commerce.operations.CustomerAccessEventRepository;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Self-service security operations of a logged-in customer: password, profile and sessions. */
@Service
public class AccountSecurityService {
    private final CustomerAccountRepository accounts;
    private final CustomerSessionRepository sessions;
    private final AccountRateLimitService rateLimits;
    private final PasswordEncoder passwords;
    private final TokenCodec tokens;
    private final AccountProperties properties;
    private final NotificationService notifications;
    private final CustomerAccessEventRepository accessEvents;
    private final AccountTokenRepository accountTokens;

    public AccountSecurityService(
        CustomerAccountRepository accounts,
        CustomerSessionRepository sessions,
        AccountRateLimitService rateLimits,
        PasswordEncoder passwords,
        TokenCodec tokens,
        AccountProperties properties,
        NotificationService notifications,
        CustomerAccessEventRepository accessEvents,
        AccountTokenRepository accountTokens
    ) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.rateLimits = rateLimits;
        this.passwords = passwords;
        this.tokens = tokens;
        this.properties = properties;
        this.notifications = notifications;
        this.accessEvents = accessEvents;
        this.accountTokens = accountTokens;
    }

    /**
     * Changes the password, revokes every other session and keeps the current one.
     * Failed current-password checks are counted per account and per client.
     */
    @Transactional
    public void changePassword(
        long accountId,
        String currentSessionToken,
        String currentPassword,
        String newPassword,
        String clientKey
    ) {
        rateLimits.consume("password-change", "acct:" + accountId, properties.getPasswordChangeMaxAttempts());
        rateLimits.consume("password-change-ip", clientKey, properties.getPasswordChangeMaxAttempts() * 4);

        CustomerAccount account = accounts.lockById(accountId)
            .filter(found -> "ACTIVE".equals(found.status()))
            .orElseThrow(() -> new AccountAuthenticationException("Invalid session."));
        if (currentPassword == null || !passwords.matches(currentPassword, account.passwordHash())) {
            throw new AccountReauthenticationException("Mevcut parola hatalı.");
        }
        AccountValidation.password(newPassword);
        if (newPassword.equals(currentPassword)) {
            throw new IllegalArgumentException("Yeni parola mevcut parolayla aynı olamaz.");
        }

        accounts.updatePassword(accountId, passwords.encode(newPassword));
        // A reset link issued before the change must not work afterwards.
        accountTokens.consumeAllPending(accountId, "PASSWORD_RESET");
        if (currentSessionToken == null || currentSessionToken.isBlank()) {
            sessions.revokeAll(accountId);
        } else {
            sessions.revokeAllExcept(accountId, tokens.sha256(currentSessionToken));
        }
        notifications.enqueuePasswordChanged(accountId, account.email());
        accessEvents.record(accountId, tokens.sha256(account.email()), "PASSWORD_CHANGED", clientHash(clientKey));
        rateLimits.clear("password-change", "acct:" + accountId);
    }

    /** Updates name and phone with an optimistic version check (stale writes get a conflict). */
    @Transactional
    public PublicAccount updateProfile(long accountId, Integer version, String fullName, String phone) {
        if (version == null) throw new IllegalArgumentException("Invalid version.");
        String cleanName = AccountValidation.optionalFullName(fullName);
        String cleanPhone = AccountValidation.optionalPhone(phone);
        if (!accounts.updateProfile(accountId, version, cleanName, cleanPhone)) {
            throw new AccountConflictException("Profil başka bir yerde değiştirilmiş. Sayfayı yenileyip tekrar dene.");
        }
        CustomerAccount account = accounts.findById(accountId).orElseThrow();
        accessEvents.record(accountId, tokens.sha256(account.email()), "PROFILE_UPDATED", null);
        return new PublicAccount(
            account.id(), account.email(), account.verified(),
            account.fullName(), account.phone(), account.version()
        );
    }

    public List<SessionRow> listSessions(long accountId, String currentSessionToken) {
        return sessions.listActive(
            accountId,
            currentSessionToken == null || currentSessionToken.isBlank() ? null : tokens.sha256(currentSessionToken)
        );
    }

    /** Returns true when the revoked session is the caller's current one. */
    @Transactional
    public boolean revokeSession(long accountId, String currentSessionToken, long sessionId) {
        long currentId = currentSessionToken == null || currentSessionToken.isBlank()
            ? -1
            : sessions.findActiveId(accountId, tokens.sha256(currentSessionToken)).orElse(-1L);
        if (!sessions.revokeOwned(accountId, sessionId)) {
            throw new AccountNotFoundException();
        }
        AccountEmail email = email(accountId);
        accessEvents.record(accountId, email.hash(), "SESSION_REVOKED", null);
        return sessionId == currentId;
    }

    @Transactional
    public int revokeOtherSessions(long accountId, String currentSessionToken) {
        if (currentSessionToken == null || currentSessionToken.isBlank()) {
            throw new AccountAuthenticationException("Invalid session.");
        }
        int revoked = sessions.revokeAllExcept(accountId, tokens.sha256(currentSessionToken));
        accessEvents.record(accountId, email(accountId).hash(), "OTHER_SESSIONS_REVOKED", null);
        return revoked;
    }

    private AccountEmail email(long accountId) {
        String email = accounts.findById(accountId).orElseThrow().email();
        return new AccountEmail(email, tokens.sha256(email));
    }

    private String clientHash(String clientKey) {
        return tokens.sha256(clientKey == null || clientKey.isBlank() ? "unknown" : clientKey);
    }

    private record AccountEmail(String value, String hash) {}
}
