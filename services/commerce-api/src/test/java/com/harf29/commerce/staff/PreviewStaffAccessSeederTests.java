package com.harf29.commerce.staff;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PreviewStaffAccessSeederTests {
    @Test
    void onlyExampleDomainsAreTreatedAsDemoStaff() {
        assertThat(PreviewStaffAccessSeeder.isDemoEmail("demo@example.com")).isTrue();
        assertThat(PreviewStaffAccessSeeder.isDemoEmail("ADMIN@EXAMPLE.TEST")).isTrue();
        assertThat(PreviewStaffAccessSeeder.isDemoEmail("admin@29harf.com")).isFalse();
        assertThat(PreviewStaffAccessSeeder.isDemoEmail("example.com@evil.test")).isFalse();
    }

    @Test
    void editedDemoAccountsKeepTheirRoles() {
        assertThat(PreviewStaffAccessSeeder.shouldGrantFullAccess(account("demo@example.test", 0))).isTrue();
        assertThat(PreviewStaffAccessSeeder.shouldGrantFullAccess(account("demo@example.test", 3))).isFalse();
        assertThat(PreviewStaffAccessSeeder.shouldGrantFullAccess(account("admin@29harf.com", 0))).isFalse();
    }

    private static StaffRepository.StaffAccount account(String email, long version) {
        return new StaffRepository.StaffAccount(
            1L, email, email, "hash", "ACTIVE", null, null, null, false, version);
    }
}
