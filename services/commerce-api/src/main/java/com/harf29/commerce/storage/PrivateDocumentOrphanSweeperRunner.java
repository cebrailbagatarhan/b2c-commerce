package com.harf29.commerce.storage;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic orphan sweep ({@code PRIVATE_DOCUMENTS_SWEEPER_ENABLED=true}); the bean does not exist otherwise.
 * Runs as a dry run until {@code PRIVATE_DOCUMENTS_SWEEPER_DRY_RUN=false}. Safe on several instances (deleting a
 * missing object is not an error).
 */
@Component
@ConditionalOnProperty(prefix = "private-documents.sweeper", name = "enabled", havingValue = "true")
public class PrivateDocumentOrphanSweeperRunner {
    private static final Logger log = LoggerFactory.getLogger(PrivateDocumentOrphanSweeperRunner.class);

    private final JdbcTemplate jdbc;
    private final PrivateDocumentStores stores;
    private final PrivateDocumentProperties properties;
    private final StaffAuditRepository audit;

    public PrivateDocumentOrphanSweeperRunner(
        JdbcTemplate jdbc, PrivateDocumentStores stores, PrivateDocumentProperties properties, StaffAuditRepository audit
    ) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.properties = properties;
        this.audit = audit;
    }

    @Scheduled(
        fixedDelayString = "${private-documents.sweeper.interval-ms:21600000}",
        initialDelayString = "${private-documents.sweeper.initial-delay-ms:600000}"
    )
    public void run() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Özel belge sahipsiz nesne taraması başarısız: {}", e.getClass().getSimpleName());
        }
    }

    public PrivateDocumentOrphanSweeper.Result runOnce() {
        var s3 = stores.s3IfConfigured().orElseThrow(() -> new IllegalStateException(
            "private-documents.sweeper.enabled=true requires private-documents.s3.enabled=true."));
        var c = properties.getSweeper();
        return new PrivateDocumentOrphanSweeper(jdbc, s3, audit)
            .run(c.isDryRun(), Duration.ofHours(Math.max(1, c.getGraceHours())), c.getPageSize(), c.getMaxDeletes());
    }
}
