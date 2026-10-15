package com.harf29.commerce.webvitals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class WebVitalsIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("staff.bootstrap-email", () -> "vitals-admin@example.test");
        r.add("staff.bootstrap-password", () -> "VitalsAdmin-Test-1234");
        r.add("staff.session-cookie-name", () -> "29harf_staff");
        r.add("staff.cookie-secure", () -> "false");
        r.add("webvitals.max-requests-per-minute-per-client", () -> "20");
        r.add("webvitals.max-body-bytes", () -> "2048");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StaffService staffService;
    @Autowired WebVitalsService service;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    private static final String INGEST = "/api/v1/telemetry/web-vitals";
    private static final String ADMIN = "/api/v1/admin/analytics/web-vitals";

    @BeforeEach
    void reset() {
        jdbc.update("delete from web_vitals_hourly");
    }

    private static String sample(String name, String value, String route) {
        return "{\"name\":\"" + name + "\",\"value\":" + value + ",\"rating\":\"good\",\"route\":\"" + route
            + "\",\"navigationType\":\"navigate\"}";
    }

    private static String body(String device, String... samples) {
        return "{\"device\":\"" + device + "\",\"samples\":[" + String.join(",", samples) + "]}";
    }

    private MockHttpServletRequestBuilder beacon(String client, String content) {
        // sendBeacon with a string body sends text/plain; no cookie, no CSRF token, no authentication.
        return post(INGEST).header("X-Forwarded-For", client).contentType(MediaType.TEXT_PLAIN).content(content);
    }

    private long total() {
        return jdbc.queryForObject("select coalesce(sum(samples), 0) from web_vitals_hourly", Long.class);
    }

    @Test
    void anonymousBeaconsAreAggregatedIntoOneCounterRowPerBucket() throws Exception {
        String payload = body("mobile", sample("LCP", "2400", "/urun/[slug]"), sample("CLS", "0.04", "/urun/[slug]"));
        for (int i = 0; i < 3; i++) mvc.perform(beacon("203.0.113.10", payload)).andExpect(status().isNoContent());

        assertThat(total()).isEqualTo(6);
        List<Map<String, Object>> rows = jdbc.queryForList("select * from web_vitals_hourly order by metric");
        assertThat(rows).hasSize(2); // raw events are not kept: three beacons, two counter rows
        assertThat(rows).extracting(r -> r.get("samples")).containsOnly(3L);
        assertThat(rows).extracting(r -> r.get("route")).containsOnly("/urun/[slug]");
        assertThat(rows).extracting(r -> r.get("device")).containsOnly("mobile");
        // Hour-aligned bucket, nothing resembling an identifier in the table.
        assertThat(jdbc.queryForObject("select count(*) from web_vitals_hourly where bucket_hour <> date_trunc('hour', bucket_hour)", Long.class)).isZero();
    }

    @Test
    void invalidPayloadsAreRejectedAndStoreNothing() throws Exception {
        String[] invalid = {
            "not json", "[]", body("mobile"),
            body("tablet", sample("LCP", "1000", "/")),
            body("mobile", sample("LCP", "1000", "/urun/daily-grid-defter?utm=a")),
            body("mobile", sample("LCP", "-5", "/")),
            body("mobile", sample("FID", "5", "/")),
            "{\"device\":\"mobile\",\"email\":\"a@example.test\",\"samples\":[" + sample("LCP", "1", "/") + "]}",
        };
        for (String payload : invalid) {
            mvc.perform(beacon("203.0.113.11", payload)).andExpect(status().isBadRequest());
        }
        assertThat(total()).isZero();
    }

    @Test
    void oversizedBodiesAreRejectedBeforeParsing() throws Exception {
        String huge = body("mobile", sample("LCP", "1000", "/")) + " ".repeat(4096);
        mvc.perform(beacon("203.0.113.12", huge)).andExpect(status().isContentTooLarge());
        assertThat(total()).isZero();
    }

    @Test
    void ingestIsRateLimitedPerClient() throws Exception {
        String payload = body("desktop", sample("TTFB", "300", "/"));
        for (int i = 0; i < 20; i++) mvc.perform(beacon("203.0.113.20", payload)).andExpect(status().isNoContent());
        mvc.perform(beacon("203.0.113.20", payload)).andExpect(status().isTooManyRequests())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Retry-After"));
        // Another client is unaffected.
        mvc.perform(beacon("203.0.113.21", payload)).andExpect(status().isNoContent());
        assertThat(total()).isEqualTo(21);
    }

    @Test
    void adminSummaryComputesP75PerRouteMetricAndDeviceForAdminAndManagementOnly() throws Exception {
        // 8 mobile LCP samples at 1200 ms (bucket (1000,1500]) and 4 desktop samples at 5200 ms (poor).
        for (int i = 0; i < 8; i++) mvc.perform(beacon("203.0.113.30", body("mobile", sample("LCP", "1200", "/")))).andExpect(status().isNoContent());
        for (int i = 0; i < 4; i++) mvc.perform(beacon("203.0.113.31", body("desktop", sample("LCP", "5200", "/")))).andExpect(status().isNoContent());
        // An old hour must not leak into the 24 h window but must into 7 d.
        jdbc.update("""
            insert into web_vitals_hourly(bucket_hour, route, metric, device, bucket, samples)
            values (date_trunc('hour', now(), 'UTC') - interval '3 days', '/', 'LCP', 'mobile', 0, 100)
            """);

        createStaff("vitals-support@example.test", "SUPPORT");
        createStaff("vitals-mgmt@example.test", "MANAGEMENT");
        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        mvc.perform(get(ADMIN).cookie(login("vitals-support@example.test", "VitalsRole-Test-1234"))).andExpect(status().isForbidden());
        mvc.perform(get(ADMIN).param("window", "30d").cookie(login("vitals-admin@example.test", "VitalsAdmin-Test-1234"))).andExpect(status().isBadRequest());

        for (Cookie viewer : new Cookie[] {
            login("vitals-admin@example.test", "VitalsAdmin-Test-1234"), login("vitals-mgmt@example.test", "VitalsRole-Test-1234")}) {
            JsonNode day = json.readTree(mvc.perform(get(ADMIN).cookie(viewer)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
            assertThat(day.path("window").asText()).isEqualTo("24h");
            assertThat(day.path("thresholds")).hasSize(5);
            JsonNode mobile = row(day, "/", "LCP", "mobile");
            assertThat(mobile.path("samples").asLong()).isEqualTo(8);
            assertThat(mobile.path("p75").asDouble()).isEqualTo(1375.0);
            assertThat(mobile.path("rating").asText()).isEqualTo("good");
            assertThat(mobile.path("lowSample").asBoolean()).isTrue();
            JsonNode desktop = row(day, "/", "LCP", "desktop");
            assertThat(desktop.path("rating").asText()).isEqualTo("poor");
            assertThat(desktop.path("poor").asLong()).isEqualTo(4);
        }
        JsonNode week = json.readTree(mvc.perform(get(ADMIN).param("window", "7d").cookie(login("vitals-admin@example.test", "VitalsAdmin-Test-1234")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(row(week, "/", "LCP", "mobile").path("samples").asLong()).isEqualTo(108);
    }

    @Test
    void retentionDeletesOnlyRowsOlderThanTheConfiguredDays() {
        jdbc.update("""
            insert into web_vitals_hourly(bucket_hour, route, metric, device, bucket, samples)
            values (date_trunc('hour', now(), 'UTC') - interval '40 days', '/', 'LCP', 'mobile', 1, 5),
                   (date_trunc('hour', now(), 'UTC') - interval '10 days', '/', 'LCP', 'mobile', 1, 7)
            """);
        assertThat(service.purgeOlderThanDays(30)).isEqualTo(1);
        assertThat(total()).isEqualTo(7);
    }

    private static JsonNode row(JsonNode summary, String route, String metric, String device) {
        for (JsonNode row : summary.path("rows")) {
            if (row.path("route").asText().equals(route) && row.path("metric").asText().equals(metric)
                && row.path("device").asText().equals(device)) return row;
        }
        throw new AssertionError("row not found: " + route + " " + metric + " " + device);
    }

    private Cookie login(String email, String password) {
        return new Cookie("29harf_staff", staffService.login(email, password, "vitals-tests").sessionToken());
    }

    private void createStaff(String email, String role) {
        jdbc.update("delete from staff_accounts where normalized_email = ?", email);
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("VitalsRole-Test-1234"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
    }
}
