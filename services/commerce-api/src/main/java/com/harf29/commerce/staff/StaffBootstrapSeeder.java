package com.harf29.commerce.staff;

import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class StaffBootstrapSeeder implements CommandLineRunner {
    private final StaffProperties properties;
    private final StaffRepository staff;
    private final PasswordEncoder passwords;

    public StaffBootstrapSeeder(
        StaffProperties properties,
        StaffRepository staff,
        PasswordEncoder passwords
    ) {
        this.properties = properties;
        this.staff = staff;
        this.passwords = passwords;
    }

    @Override
    public void run(String... args) {
        if (!properties.bootstrapConfigured()) return;

        String email = properties.getBootstrapEmail();
        String normalized = StaffRepository.normalize(email);
        var existing = staff.findByNormalizedEmail(normalized);
        if (existing.isPresent()) {
            StaffRepository.StaffAccount account = existing.orElseThrow();
            staff.ensureAdminRoles(account.id());
            if (properties.isBootstrapResetExistingPassword()) {
                staff.updatePassword(
                    account.id(),
                    passwords.encode(properties.getBootstrapPassword())
                );
            }
            return;
        }

        staff.createAdmin(
            email,
            passwords.encode(properties.getBootstrapPassword())
        );
    }
}
