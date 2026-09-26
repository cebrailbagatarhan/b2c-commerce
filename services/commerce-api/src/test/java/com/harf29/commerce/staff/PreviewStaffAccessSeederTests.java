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
}
