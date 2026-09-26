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
        if (staff.count() > 0) return;

        staff.createAdmin(
            properties.getBootstrapEmail(),
            passwords.encode(properties.getBootstrapPassword())
        );
    }
}
