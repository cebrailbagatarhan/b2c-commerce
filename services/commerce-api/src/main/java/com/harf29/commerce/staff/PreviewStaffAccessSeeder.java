package com.harf29.commerce.staff;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class PreviewStaffAccessSeeder implements CommandLineRunner {
    private final StaffRepository staff;
    private final boolean previewMode;

    public PreviewStaffAccessSeeder(
        StaffRepository staff,
        @Value("${account.preview-mode:false}") boolean previewMode
    ) {
        this.staff = staff;
        this.previewMode = previewMode;
    }

    @Override
    public void run(String... args) {
        if (!previewMode) return;

        staff.list().stream()
            .filter(account -> isDemoEmail(account.normalizedEmail()))
            .forEach(account -> staff.ensureFullAccessRoles(account.id()));
    }

    static boolean isDemoEmail(String email) {
        if (email == null) return false;
        String normalized = email.trim().toLowerCase(java.util.Locale.ROOT);
        return normalized.endsWith("@example.com") || normalized.endsWith("@example.test");
    }
}
