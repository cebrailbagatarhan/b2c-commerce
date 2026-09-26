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
        if (staff.findByNormalizedEmail(StaffRepository.normalize(email)).isPresent()) return;

        staff.createAdmin(
            email,
            passwords.encode(properties.getBootstrapPassword())
        );
    }
}
