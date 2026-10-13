package com.harf29.commerce.staff;

import com.harf29.commerce.account.TokenCodec;
import com.harf29.commerce.account.AccountRateLimitService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.harf29.commerce.account.AccountValidation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffService {
    private final StaffRepository staff;
    private final StaffSessionRepository sessions;
    private final StaffAuditRepository audit;
    private final StaffProperties properties;
    private final PasswordEncoder passwords;
    private final TokenCodec tokens;
    // Hash of a random value at the encoder's own cost; used only to equalize login timing.
    private final String dummyPasswordHash;
    private final AccountRateLimitService rateLimits;

    public StaffService(
        StaffRepository staff,
        StaffSessionRepository sessions,
        StaffAuditRepository audit,
        StaffProperties properties,
        PasswordEncoder passwords,
        TokenCodec tokens,
        AccountRateLimitService rateLimits
    ) {
        this.staff = staff;
        this.sessions = sessions;
        this.audit = audit;
        this.properties = properties;
        this.passwords = passwords;
        this.dummyPasswordHash = passwords.encode(java.util.UUID.randomUUID().toString());
        this.tokens = tokens;
        this.rateLimits = rateLimits;
    }

    public LoginResult login(String email, String password, String clientKey) {
        String normalized = StaffRepository.normalize(email);
        rateLimits.consume(
            "staff-login",
            normalized + ":" + (clientKey == null ? "unknown" : clientKey),
            properties.getLoginMaxAttempts()
        );
        rateLimits.consume("staff-login-email", normalized, properties.getLoginEmailMaxAttempts());
        StaffRepository.StaffAccount account = staff.findByNormalizedEmail(normalized).orElse(null);
        if (account == null) {
            // Same bcrypt cost as a real check, so response time does not reveal unknown emails.
            passwords.matches(password == null ? "" : password, dummyPasswordHash);
            throw new StaffAuthenticationException("Geçersiz personel bilgileri.");
        }

        boolean passwordMatches = passwords.matches(
            password == null ? "" : password,
            account.passwordHash()
        );
        if (!"ACTIVE".equals(account.status()) || password == null || !passwordMatches) {
            throw new StaffAuthenticationException("Geçersiz personel bilgileri.");
        }

        String rawToken = tokens.randomToken();
        OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC)
            .plusHours(Math.max(1, properties.getSessionTtlHours()));
        sessions.create(account.id(), tokens.sha256(rawToken), expiresAt);
        rateLimits.clear(
            "staff-login",
            normalized + ":" + (clientKey == null ? "unknown" : clientKey)
        );
        rateLimits.clear("staff-login-email", normalized);
        Set<String> roles = staff.roles(account.id());
        audit.record(account.id(), "STAFF_LOGIN", "STAFF_ACCOUNT", Long.toString(account.id()), java.util.Map.of());

        return new LoginResult(
            new PublicStaff(account.id(), account.email(), roles, account.displayName(), account.mustChangePassword()),
            rawToken,
            expiresAt
        );
    }

    public PublicStaff me(StaffPrincipal principal) {
        String displayName = staff.findById(principal.staffId())
            .map(StaffRepository.StaffAccount::displayName)
            .orElse(null);
        return new PublicStaff(
            principal.staffId(), principal.email(), principal.roles(),
            displayName, principal.mustChangePassword()
        );
    }

    public void logout(String rawToken, StaffPrincipal principal) {
        if (rawToken != null && !rawToken.isBlank()) {
            sessions.revoke(tokens.sha256(rawToken));
        }
        if (principal != null) {
            audit.record(
                principal.staffId(),
                "STAFF_LOGOUT",
                "STAFF_ACCOUNT",
                Long.toString(principal.staffId()),
                java.util.Map.of()
            );
        }
    }

    /**
     * Self-service password change. Verifies the current password, revokes every other session of
     * the account, clears the must-change flag and records an audit event without secrets.
     */
    @Transactional
    public void changePassword(StaffPrincipal principal, String currentToken, String current, String next) {
        rateLimits.consume(
            "staff-password",
            Long.toString(principal.staffId()),
            properties.getLoginEmailMaxAttempts()
        );
        StaffRepository.StaffAccount account = staff.findById(principal.staffId())
            .filter(a -> "ACTIVE".equals(a.status()))
            .orElseThrow(() -> new StaffAuthenticationException("Oturum geçersiz."));
        if (current == null || !passwords.matches(current, account.passwordHash())) {
            throw new IllegalArgumentException("Mevcut parola hatalı.");
        }
        AccountValidation.password(next);
        if (next.equals(current)) {
            throw new IllegalArgumentException("Yeni parola mevcut paroladan farklı olmalıdır.");
        }
        staff.setPassword(account.id(), passwords.encode(next), false);
        int revoked = currentToken == null || currentToken.isBlank()
            ? sessions.revokeAll(account.id())
            : sessions.revokeAllExcept(account.id(), tokens.sha256(currentToken));
        audit.record(account.id(), "STAFF_PASSWORD_CHANGE", "STAFF_ACCOUNT",
            Long.toString(account.id()),
            java.util.Map.of("changed", java.util.List.of("password"),
                "wasForced", account.mustChangePassword(), "otherSessionsRevoked", revoked));
        rateLimits.clear("staff-password", Long.toString(account.id()));
    }

    public record PublicStaff(long id, String email, Set<String> roles,
                              String displayName, boolean mustChangePassword) {}
    public record LoginResult(PublicStaff staff, String sessionToken, OffsetDateTime expiresAt) {}
}
