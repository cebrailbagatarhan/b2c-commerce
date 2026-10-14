package com.harf29.commerce.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountMailService;
import com.harf29.commerce.notification.NotificationOutboxRepository;
import com.harf29.commerce.notification.NotificationProperties;
import com.harf29.commerce.notification.NotificationWorker;
import com.harf29.commerce.staff.StaffRepository;
import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Worker and account mails land in the dev mailbox; only ADMIN can read it. */
@SpringBootTest(properties = {
    "account.preview-mode=true", "account.cookie-secure=false",
    "account.mail.storefront-base-url=https://shop.example.test",
    "staff.session-cookie-name=29harf_staff", "staff.cookie-secure=false",
    "mail.provider=dev-mailbox", "notification.worker-delay-ms=3600000"
})
@AutoConfigureMockMvc
@Testcontainers
class DevMailboxIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired MockMvc mvc;
    @Autowired StaffService staffService;
    @Autowired StaffRepository staff;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationOutboxRepository outbox;
    @Autowired NotificationProperties notificationProperties;
    @Autowired NotificationWorker worker;
    @Autowired AccountMailService accountMail;
    @Autowired DevMailbox mailbox;
    @Autowired MailSender sender;

    @Test
    void renderedWorkerAndAccountMailsAppearForAdminsOnly() throws Exception {
        assertThat(sender).isInstanceOf(DevMailboxMailSender.class);
        mailbox.clear();
        jdbc.update("delete from notification_outbox");
        outbox.enqueue("dev-1", null, "alice@example.test", "PASSWORD_CHANGED", "{}");
        notificationProperties.setWorkerEnabled(true);
        try {
            worker.run();
        } finally {
            notificationProperties.setWorkerEnabled(false);
        }
        assertThat(outbox.recent(5).getFirst().status()).isEqualTo("SENT");
        accountMail.sendVerification("bob@example.test", "tok-" + "x".repeat(40));

        String password = "Test-" + UUID.randomUUID();
        String adminEmail = "admin-" + UUID.randomUUID() + "@example.test";
        staff.createAdmin(adminEmail, passwords.encode(password));
        Cookie admin = new Cookie("29harf_staff", staffService.login(adminEmail, password, "local-test").sessionToken());
        String supportEmail = "support-" + UUID.randomUUID() + "@example.test";
        Long supportId = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, supportEmail, supportEmail, passwords.encode(password));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, 'SUPPORT')", supportId);
        Cookie support = new Cookie("29harf_staff", staffService.login(supportEmail, password, "local-test").sessionToken());

        String body = mvc.perform(get("/api/v1/admin/dev-mailbox").cookie(admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].subject").value("29 Harf AVM e-posta doğrulama"))
            .andExpect(jsonPath("$[0].recipientMasked").value("b***@example.test"))
            .andExpect(jsonPath("$[1].recipientMasked").value("a***@example.test"))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("https://shop.example.test/hesap/dogrula?token=")
            .doesNotContain("alice@example.test").doesNotContain("bob@example.test");

        mvc.perform(get("/api/v1/admin/dev-mailbox").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/dev-mailbox")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/account/me").cookie(admin)).andExpect(status().isUnauthorized());
    }
}
