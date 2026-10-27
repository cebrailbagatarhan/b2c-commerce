package com.harf29.commerce.staff;

import java.util.List;
import java.util.Map;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the bootstrap administrator on first start.
 *
 * <p>Roles are assigned only when the account is created: later role changes made in the staff
 * management UI must survive restarts. The explicit break-glass option
 * {@code staff.bootstrap-reset-existing-password} is the one exception: it resets the password to the
 * configured value, re-activates the account, restores the ADMIN/MANAGEMENT roles, revokes all of its
 * sessions and writes a staff audit event. It does nothing when the password already matches and the
 * account is active, so leaving the option enabled does not churn sessions or audit rows on every restart.
 */
@Component
public class StaffBootstrapSeeder implements CommandLineRunner {
    private final StaffProperties properties;
    private final StaffRepository staff;
    private final PasswordEncoder passwords;
    private final StaffSessionRepository sessions;
    private final StaffAuditRepository audit;
    private final StaffTwoFactorService twoFactor;

    public StaffBootstrapSeeder(
        StaffProperties properties,
        StaffRepository staff,
        PasswordEncoder passwords,
        StaffSessionRepository sessions,
        StaffAuditRepository audit,
        StaffTwoFactorService twoFactor
    ) {
        this.twoFactor = twoFactor;
        this.properties = properties;
        this.staff = staff;
        this.passwords = passwords;
        this.sessions = sessions;
        this.audit = audit;
    }

    @Override
    public void run(String... args) {
        if (!properties.bootstrapConfigured()) return;

        String email = properties.getBootstrapEmail();
        String normalized = StaffRepository.normalize(email);
        var existing = staff.findByNormalizedEmail(normalized);
        if (existing.isPresent()) {
            if (properties.isBootstrapResetExistingPassword()) {
                reset(existing.orElseThrow());
            }
            if (properties.isBootstrapResetTwoFactor()) {
                // Emergency path for the last ADMIN who lost the authenticator and the recovery codes.
                var account = existing.orElseThrow();
                if (twoFactor.removeForBootstrap(account.id())) {
                    int revoked = sessions.revokeAll(account.id());
                    audit.record(account.id(), "STAFF_BOOTSTRAP_2FA_RESET", "STAFF_ACCOUNT",
                        Long.toString(account.id()), Map.of("changed", List.of("twoFactor"), "sessionsRevoked", revoked));
                }
            }
            return;
        }

        staff.createAdmin(
            email,
            passwords.encode(properties.getBootstrapPassword())
        );
    }

    private void reset(StaffRepository.StaffAccount account) {
        boolean samePassword = passwords.matches(properties.getBootstrapPassword(), account.passwordHash());
        if (samePassword && "ACTIVE".equals(account.status())) return;

        staff.setPassword(account.id(), passwords.encode(properties.getBootstrapPassword()), false);
        if (!"ACTIVE".equals(account.status())) staff.setStatus(account.id(), "ACTIVE");
        staff.ensureAdminRoles(account.id());
        int revoked = sessions.revokeAll(account.id());
        audit.record(account.id(), "STAFF_BOOTSTRAP_RESET", "STAFF_ACCOUNT", Long.toString(account.id()),
            Map.of("changed", List.of("password", "status", "roles"),
                "statusBefore", account.status(), "statusAfter", "ACTIVE", "sessionsRevoked", revoked));
    }
}
