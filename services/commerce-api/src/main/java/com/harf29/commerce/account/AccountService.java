package com.harf29.commerce.account;

import com.harf29.commerce.notification.NotificationService;
import com.harf29.commerce.operations.CustomerAccessEventRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

@Service
public class AccountService {
    private final CustomerAccountRepository accounts;
    private final CustomerSessionRepository sessions;
    private final AccountTokenRepository accountTokens;
    // Hash of a random value at the encoder's own cost; used only to equalize login timing.
    private final String dummyPasswordHash;
    private final AccountRateLimitService rateLimits;
    private final PasswordEncoder passwords;
    private final TokenCodec tokens;
    private final AccountProperties properties;
    private final NotificationService notifications;
    private final CustomerAccessEventRepository accessEvents;

    public AccountService(
        CustomerAccountRepository accounts,
        CustomerSessionRepository sessions,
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
        this.accountTokens = accountTokens;
        this.rateLimits = rateLimits;
        this.passwords = passwords;
        this.dummyPasswordHash = passwords.encode(java.util.UUID.randomUUID().toString());
        this.tokens = tokens;
        this.properties = properties;
        this.notifications = notifications;
        this.accessEvents = accessEvents;
    }

    @Transactional
    public RegistrationResult register(String email, String password, String clientKey) {
        String normalized = AccountValidation.normalizedEmail(email);
        AccountValidation.password(password);
        if (properties.isPreviewMode() && !normalized.endsWith("@example.test")) {
            throw new IllegalArgumentException("Preview accounts must use @example.test.");
        }

        rateLimits.consume("register-ip", ipSubject(clientKey), properties.getIpRegisterMaxAttempts());
        rateLimits.consume(
            "register",
            normalized + ":" + clientKey,
            properties.getRegisterMaxAttempts()
        );

        // Same bcrypt cost on both paths so timing does not reveal an existing address.
        String passwordHash = passwords.encode(password);
        Optional<CustomerAccount> existing = accounts.findByNormalizedEmail(normalized);
        if (existing.isPresent()) {
            notifyExistingOwner(existing.orElseThrow(), normalized);
            return new RegistrationResult(true, null);
        }

        try {
            CustomerAccount account = accounts.create(normalized, normalized, passwordHash);
            String verificationToken = tokens.randomToken();
            accountTokens.create(
                account.id(),
                "VERIFY_EMAIL",
                tokens.sha256(verificationToken),
                Instant.now().plus(properties.getVerificationTtlMinutes(), ChronoUnit.MINUTES)
            );
            if (!properties.isExposeTestTokens()) {
                notifications.enqueueVerification(account.id(), normalized, verificationToken);
            }
            accessEvents.record(
                account.id(),
                tokens.sha256(normalized),
                "REGISTERED",
                clientHash(clientKey)
            );
            return new RegistrationResult(
                true,
                properties.isExposeTestTokens() ? verificationToken : null
            );
        } catch (DuplicateKeyException exception) {
            // Lost a race with a concurrent registration of the same address: answer the same way.
            // The failed statement poisoned the transaction, so roll it back quietly.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new RegistrationResult(true, null);
        }
    }

    /**
     * Registering an address that already has an account answers exactly like a new registration;
     * the owner gets the news by e-mail instead. Unverified owners get a fresh verification link,
     * verified ones a "you already have an account" notice with a reset link. At most one notice
     * per address per rate window, so the form cannot be used to spam a mailbox.
     */
    private void notifyExistingOwner(CustomerAccount account, String normalized) {
        if ("DELETED".equals(account.status()) || properties.isExposeTestTokens()) return;
        if (!rateLimits.tryConsume("register-notice", normalized, 1)) return;
        if (!account.verified()) {
            String verificationToken = tokens.randomToken();
            accountTokens.create(
                account.id(),
                "VERIFY_EMAIL",
                tokens.sha256(verificationToken),
                Instant.now().plus(properties.getVerificationTtlMinutes(), ChronoUnit.MINUTES)
            );
            notifications.enqueueVerification(account.id(), normalized, verificationToken);
            return;
        }
        String resetToken = tokens.randomToken();
        accountTokens.create(
            account.id(),
            "PASSWORD_RESET",
            tokens.sha256(resetToken),
            Instant.now().plus(properties.getPasswordResetTtlMinutes(), ChronoUnit.MINUTES)
        );
        notifications.enqueueAccountExists(account.id(), normalized, resetToken);
    }

    @Transactional
    public PublicAccount verifyEmail(String token) {
        Optional<Long> accountId = accountTokens.consume("VERIFY_EMAIL", tokens.sha256(requireToken(token)));
        if (accountId.isEmpty()) {
            throw new IllegalArgumentException("Verification token is invalid or expired.");
        }
        long id = accountId.orElseThrow();
        accounts.markVerified(id);
        CustomerAccount account = accounts.findById(id).orElseThrow();
        accessEvents.record(
            id,
            tokens.sha256(account.email()),
            "EMAIL_VERIFIED",
            null
        );
        return publicAccount(account);
    }

    public LoginResult login(String email, String password, String clientKey) {
        return login(email, password, clientKey, null);
    }

    public LoginResult login(String email, String password, String clientKey, String userAgent) {
        String normalized = AccountValidation.normalizedEmail(email);
        rateLimits.consume("login-ip", ipSubject(clientKey), properties.getIpLoginMaxAttempts());
        rateLimits.consume(
            "login",
            normalized + ":" + clientKey,
            properties.getLoginMaxAttempts()
        );
        rateLimits.consume("login-email", normalized, properties.getLoginEmailMaxAttempts());

        Optional<CustomerAccount> found = accounts.findByNormalizedEmail(normalized);
        if (found.isEmpty()) {
            // Same bcrypt cost as a real check, so response time does not reveal unknown emails.
            passwords.matches(password == null ? "" : password, dummyPasswordHash);
            accessEvents.record(
                null,
                tokens.sha256(normalized),
                "LOGIN_FAILED",
                clientHash(clientKey)
            );
            throw new AccountAuthenticationException("Invalid credentials.");
        }

        CustomerAccount account = found.orElseThrow();
        boolean passwordMatches = passwords.matches(password, account.passwordHash());
        if (!"ACTIVE".equals(account.status()) || !passwordMatches) {
            accessEvents.record(
                account.id(),
                tokens.sha256(normalized),
                "LOGIN_FAILED",
                clientHash(clientKey)
            );
            throw new AccountAuthenticationException("Invalid credentials.");
        }
        if (!account.verified()) {
            accessEvents.record(
                account.id(),
                tokens.sha256(normalized),
                "LOGIN_FAILED",
                clientHash(clientKey)
            );
            throw new AccountAuthenticationException("Email verification is required.");
        }

        rateLimits.clear("login", normalized + ":" + clientKey);
        rateLimits.clear("login-email", normalized);
        String sessionToken = tokens.randomToken();
        Instant expiresAt = Instant.now().plus(properties.getSessionTtlHours(), ChronoUnit.HOURS);
        sessions.create(
            account.id(), tokens.sha256(sessionToken), expiresAt, UserAgentSummary.of(userAgent)
        );
        accessEvents.record(
            account.id(),
            tokens.sha256(normalized),
            "LOGIN_SUCCEEDED",
            clientHash(clientKey)
        );
        return new LoginResult(publicAccount(account), sessionToken, expiresAt);
    }

    public void logout(String rawSessionToken) {
        if (rawSessionToken != null && !rawSessionToken.isBlank()) {
            sessions.revoke(tokens.sha256(rawSessionToken));
        }
    }

    @Transactional
    public PasswordResetRequestResult requestPasswordReset(String email, String clientKey) {
        String normalized = AccountValidation.normalizedEmail(email);
        rateLimits.consume("password-reset-ip", ipSubject(clientKey), properties.getIpResetMaxAttempts());
        rateLimits.consume(
            "password-reset",
            normalized + ":" + clientKey,
            properties.getResetMaxAttempts()
        );

        Optional<CustomerAccount> account = accounts.findByNormalizedEmail(normalized);
        if (account.isEmpty()) {
            return new PasswordResetRequestResult(true, null);
        }

        String resetToken = tokens.randomToken();
        accountTokens.create(
            account.orElseThrow().id(),
            "PASSWORD_RESET",
            tokens.sha256(resetToken),
            Instant.now().plus(properties.getPasswordResetTtlMinutes(), ChronoUnit.MINUTES)
        );
        if (!properties.isExposeTestTokens()) {
            notifications.enqueuePasswordReset(account.orElseThrow().id(), normalized, resetToken);
        }
        accessEvents.record(
            account.orElseThrow().id(),
            tokens.sha256(normalized),
            "PASSWORD_RESET_REQUESTED",
            clientHash(clientKey)
        );
        return new PasswordResetRequestResult(
            true,
            properties.isExposeTestTokens() ? resetToken : null
        );
    }

    @Transactional
    public VerificationResendResult resendVerification(String email, String clientKey) {
        String normalized = AccountValidation.normalizedEmail(email);

        rateLimits.consume("password-reset-ip", ipSubject(clientKey), properties.getIpResetMaxAttempts());
        rateLimits.consume(
            "verification-resend",
            normalized + ":" + clientKey,
            properties.getResetMaxAttempts()
        );

        Optional<CustomerAccount> account = accounts.findByNormalizedEmail(normalized);
        if (account.isEmpty() || account.orElseThrow().verified()) {
            return new VerificationResendResult(true, null);
        }

        String verificationToken = tokens.randomToken();
        accountTokens.create(
            account.orElseThrow().id(),
            "VERIFY_EMAIL",
            tokens.sha256(verificationToken),
            Instant.now().plus(properties.getVerificationTtlMinutes(), ChronoUnit.MINUTES)
        );

        if (!properties.isExposeTestTokens()) {
            notifications.enqueueVerification(account.orElseThrow().id(), normalized, verificationToken);
        }

        return new VerificationResendResult(
            true,
            properties.isExposeTestTokens() ? verificationToken : null
        );
    }

    @Transactional
    public void confirmPasswordReset(String token, String newPassword) {
        AccountValidation.password(newPassword);
        Optional<Long> accountId = accountTokens.consume(
            "PASSWORD_RESET",
            tokens.sha256(requireToken(token))
        );
        if (accountId.isEmpty()) {
            throw new IllegalArgumentException("Reset token is invalid or expired.");
        }
        long id = accountId.orElseThrow();
        accounts.updatePassword(id, passwords.encode(newPassword));
        sessions.revokeAll(id);
        CustomerAccount account = accounts.findById(id).orElseThrow();
        accessEvents.record(
            id,
            tokens.sha256(account.email()),
            "PASSWORD_RESET_COMPLETED",
            null
        );
    }

    public PublicAccount me(long accountId) {
        return publicAccount(accounts.findById(accountId).orElseThrow());
    }

    private PublicAccount publicAccount(CustomerAccount account) {
        return new PublicAccount(
            account.id(), account.email(), account.verified(),
            account.fullName(), account.phone(), account.version()
        );
    }

    private static String ipSubject(String clientKey) {
        return clientKey == null || clientKey.isBlank() ? "unknown" : clientKey;
    }

    private String clientHash(String clientKey) {
        String value = clientKey == null || clientKey.isBlank() ? "unknown" : clientKey;
        return tokens.sha256(value);
    }

    private String requireToken(String token) {
        if (token == null || token.length() < 32 || token.length() > 128) {
            throw new IllegalArgumentException("Invalid token.");
        }
        return token;
    }

    public record PublicAccount(
        long id, String email, boolean emailVerified,
        String fullName, String phone, int version
    ) {}
    public record RegistrationResult(boolean accepted, String testVerificationToken) {}
    public record LoginResult(PublicAccount account, String sessionToken, Instant expiresAt) {}
    public record PasswordResetRequestResult(boolean accepted, String testResetToken) {}
    public record VerificationResendResult(boolean accepted, String testVerificationToken) {}
}
