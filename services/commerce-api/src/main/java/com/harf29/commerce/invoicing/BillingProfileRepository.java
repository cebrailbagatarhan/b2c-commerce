package com.harf29.commerce.invoicing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class BillingProfileRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public BillingProfileRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public BillingProfile draft(long draftId) {
        String snapshot = jdbc.queryForObject("select billing_profile_snapshot::text from checkout_drafts where id = ?", String.class, draftId);
        return snapshot == null ? BillingProfile.individual() : json.readValue(snapshot, BillingProfile.class);
    }

    public void save(long draftId, BillingProfile profile) {
        jdbc.update("update checkout_drafts set billing_profile_snapshot = ?::jsonb where id = ?", json.writeValueAsString(profile), draftId);
    }

    public void snapshotOrder(long orderId, long draftId) {
        // Called inside order preparation's transaction while its checkout row is locked.
        jdbc.update("""
            update commerce_orders set billing_profile_snapshot =
                (select billing_profile_snapshot from checkout_drafts where id = ?)
            where id = ? and billing_profile_snapshot is null
            """, draftId, orderId);
    }
}
