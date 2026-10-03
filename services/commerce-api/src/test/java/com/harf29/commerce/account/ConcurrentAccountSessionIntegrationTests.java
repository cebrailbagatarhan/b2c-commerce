package com.harf29.commerce.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.staff.StaffRepository;
import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {
    "account.preview-mode=true", "account.expose-test-tokens=true",
    "account.session-cookie-name=29harf_customer", "account.cookie-secure=false",
    "staff.session-cookie-name=29harf_staff", "staff.cookie-secure=false"
})
@AutoConfigureMockMvc
@Testcontainers
class ConcurrentAccountSessionIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");
    @Autowired MockMvc mvc;
    @Autowired AccountService accounts;
    @Autowired StaffService staffService;
    @Autowired StaffRepository staff;
    @Autowired PasswordEncoder passwords;
    Cookie customerCookie;
    Cookie staffCookie;
    String customerEmail;
    String staffEmail;

    @BeforeEach void createIndependentAccounts() {
        customerEmail = "customer-" + UUID.randomUUID() + "@example.test";
        staffEmail = "staff-" + UUID.randomUUID() + "@example.test";
        String password = "Test-" + UUID.randomUUID();
        var registered = accounts.register(customerEmail, password, "local-test");
        accounts.verifyEmail(registered.testVerificationToken());
        customerCookie = new Cookie("29harf_customer", accounts.login(customerEmail, password, "local-test").sessionToken());
        staff.createAdmin(staffEmail, passwords.encode(password));
        staffCookie = new Cookie("29harf_staff", staffService.login(staffEmail, password, "local-test").sessionToken());
    }

    @Test void bothCookiesSelectTheCorrectIdentityInEitherOrder() throws Exception {
        for (Cookie[] cookies : new Cookie[][] {{staffCookie, customerCookie}, {customerCookie, staffCookie}}) {
            mvc.perform(get("/api/v1/account/me").cookie(cookies))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(customerEmail));
            mvc.perform(get("/api/v1/admin/auth/me").cookie(cookies))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(staffEmail));
        }
    }

    @Test void anAccountCannotAuthenticateAsTheOtherAccountType() throws Exception {
        mvc.perform(get("/api/v1/admin/auth/me").cookie(customerCookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/account/me").cookie(staffCookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/account/me").cookie(customerCookie, new Cookie("29harf_staff", "expired")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(customerEmail));
        mvc.perform(get("/api/v1/admin/auth/me").cookie(staffCookie, new Cookie("29harf_customer", "expired")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(staffEmail));
    }

    @Test void customerLogoutPreservesStaffAndStillRequiresCsrf() throws Exception {
        mvc.perform(post("/api/v1/account/logout").cookie(customerCookie, staffCookie))
            .andExpect(status().isForbidden());
        String csrf = "local-test-csrf";
        mvc.perform(post("/api/v1/account/logout").cookie(customerCookie, staffCookie, new Cookie(AccountCsrfFilter.COOKIE_NAME, csrf))
            .header(AccountCsrfFilter.HEADER_NAME, csrf)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/account/me").cookie(customerCookie, staffCookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/auth/me").cookie(customerCookie, staffCookie))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(staffEmail));
    }

    @Test void staffLogoutPreservesCustomerAndStillRequiresCsrf() throws Exception {
        mvc.perform(post("/api/v1/admin/auth/logout").cookie(customerCookie, staffCookie))
            .andExpect(status().isForbidden());
        String csrf = "local-test-csrf";
        mvc.perform(post("/api/v1/admin/auth/logout").cookie(customerCookie, staffCookie, new Cookie(AccountCsrfFilter.COOKIE_NAME, csrf))
            .header(AccountCsrfFilter.HEADER_NAME, csrf)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/admin/auth/me").cookie(customerCookie, staffCookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/account/me").cookie(customerCookie, staffCookie))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(customerEmail));
    }
}
