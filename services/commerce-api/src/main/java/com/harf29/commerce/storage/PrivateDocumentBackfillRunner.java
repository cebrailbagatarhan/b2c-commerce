package com.harf29.commerce.storage;

import com.harf29.commerce.staff.StaffAuditRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * One-shot start-up run of the backfill ({@code PRIVATE_DOCUMENTS_BACKFILL_ENABLED=true}); off by default. Defaults
 * to a dry run. Turn the flag off again after it finished - re-running is harmless but pointless.
 */
@Component
@ConditionalOnProperty(prefix = "private-documents.backfill", name = "enabled", havingValue = "true")
public class PrivateDocumentBackfillRunner implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PrivateDocumentStores stores;
    private final PrivateDocumentProperties properties;
    private final StaffAuditRepository audit;

    public PrivateDocumentBackfillRunner(
        JdbcTemplate jdbc, PrivateDocumentStores stores, PrivateDocumentProperties properties, StaffAuditRepository audit
    ) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.properties = properties;
        this.audit = audit;
    }

    @Override
    public void run(ApplicationArguments args) {
        PrivateDocumentStore s3 = stores.s3IfConfigured().orElseThrow(() -> new IllegalStateException(
            "private-documents.backfill.enabled=true requires private-documents.s3.enabled=true."));
        var backfill = properties.getBackfill();
        new PrivateDocumentBackfillService(jdbc, s3, audit).run(backfill.isDryRun(), backfill.getBatchSize(), backfill.getMaxRows());
    }
}
