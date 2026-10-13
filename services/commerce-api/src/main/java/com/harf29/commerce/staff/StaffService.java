package com.harf29.commerce.staff;

import com.harf29.commerce.account.TokenCodec;
import com.harf29.commerce.account.AccountRateLimitService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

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
            new PublicStaff(account.id(), account.email(), roles),
            rawToken,
            expiresAt
        );
    }

    public PublicStaff me(StaffPrincipal principal) {
        return new PublicStaff(principal.staffId(), principal.email(), principal.roles());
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

    public record PublicStaff(long id, String email, Set<String> roles) {}
    public record LoginResult(PublicStaff staff, String sessionToken, OffsetDateTime expiresAt) {}
}
