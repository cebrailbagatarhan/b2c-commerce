package com.harf29.commerce.catalog.sync;

import com.harf29.commerce.anomaly.CatalogAnomalyRecorder;
import com.harf29.commerce.catalog.cache.CatalogCacheInvalidationCoordinator;
import com.harf29.commerce.search.SearchIndexOutboxRepository;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class CatalogProjectionWriter {
    public enum SyncOperation {
        CREATE,
        UPDATE,
        UNCHANGED,
        STALE
    }

    public record ProjectionOutcome(List<SyncOperation> operations) {
        public long count(SyncOperation operation) {
            return operations.stream().filter(candidate -> candidate == operation).count();
        }
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final CatalogCacheInvalidationCoordinator cacheInvalidation;
    private final SearchIndexOutboxRepository searchOutbox;
    private final CatalogAnomalyRecorder anomalies;

    public CatalogProjectionWriter(
        JdbcTemplate jdbc,
        PlatformTransactionManager transactionManager,
        CatalogCacheInvalidationCoordinator cacheInvalidation,
        SearchIndexOutboxRepository searchOutbox,
        CatalogAnomalyRecorder anomalies
    ) {
        this.anomalies = anomalies;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.cacheInvalidation = cacheInvalidation;
        this.searchOutbox = searchOutbox;
    }

    public ProjectionOutcome apply(long syncRunId, CatalogProductSnapshot snapshot) {
        ProjectionOutcome outcome = transaction.execute(status -> applyInTransaction(syncRunId, snapshot));
        if (outcome == null) {
            throw new CatalogSyncException("Catalog projection transaction returned no result.");
        }
        if (outcome.count(SyncOperation.CREATE) > 0 || outcome.count(SyncOperation.UPDATE) > 0) {
            cacheInvalidation.invalidateAfterCommit();
        }
        return outcome;
    }

    public int reconcileCompletedFullSync(long syncRunId) {
        Integer reconciled = transaction.execute(status -> {
            List<Long> affectedProductIds = new ArrayList<>(jdbc.query("""
                select distinct s.product_id
                from catalog_skus s
                join catalog_products p on p.id = s.product_id
                where s.is_active = true
                  and p.source_kind = 'ERP'
                  and not exists (
                    select 1
                    from catalog_sync_records r
                    where r.sync_run_id = ?
                      and r.entity_type = 'SKU'
                      and r.external_id = s.erp_sku_id
                      and r.operation <> 'ERROR'
                  )
                """,
                (rs, rowNum) -> rs.getLong("product_id"),
                syncRunId
            ));
            affectedProductIds.addAll(jdbc.query("""
                select p.id
                from catalog_products p
                where p.is_active = true
                  and p.source_kind = 'ERP'
                  and not exists (
                    select 1
                    from catalog_sync_records r
                    where r.sync_run_id = ?
                      and r.entity_type = 'PRODUCT'
                      and r.external_id = p.erp_product_id
                      and r.operation <> 'ERROR'
                  )
                """,
                (rs, rowNum) -> rs.getLong("id"),
                syncRunId
            ));

            List<Long> deactivatedSkus = jdbc.queryForList("""
                update catalog_skus s
                set is_active = false, updated_at = now()
                where s.is_active = true
                  and exists (
                    select 1 from catalog_products p
                    where p.id = s.product_id and p.source_kind = 'ERP'
                  )
                  and not exists (
                    select 1
                    from catalog_sync_records r
                    where r.sync_run_id = ?
                      and r.entity_type = 'SKU'
                      and r.external_id = s.erp_sku_id
                      and r.operation <> 'ERROR'
                  )
                returning s.id
                """, Long.class, syncRunId);
            int skus = deactivatedSkus.size();
            anomalies.recordDeactivated(CatalogAnomalyRecorder.Source.ERP_RECONCILE, syncRunId, deactivatedSkus);

            int products = jdbc.update("""
                update catalog_products p
                set is_active = false, updated_at = now()
                where p.is_active = true
                  and p.source_kind = 'ERP'
                  and not exists (
                    select 1
                    from catalog_sync_records r
                    where r.sync_run_id = ?
                      and r.entity_type = 'PRODUCT'
                      and r.external_id = p.erp_product_id
                      and r.operation <> 'ERROR'
                  )
                """, syncRunId);

            affectedProductIds.stream().distinct().forEach(searchOutbox::enqueue);
            return skus + products;
        });
        int count = reconciled == null ? 0 : reconciled;
        if (count > 0) {
            cacheInvalidation.invalidateAfterCommit();
        }
        return count;
    }

    private ProjectionOutcome applyInTransaction(long syncRunId, CatalogProductSnapshot snapshot) {
        lock("product:" + snapshot.erpProductId());

        Long brandId = upsertBrand(snapshot.brand());
        String productChecksum = CatalogSnapshotChecksum.product(snapshot);
        ExistingProduct existingProduct = findProduct(snapshot.erpProductId());
        ProductResult productResult = applyProduct(existingProduct, snapshot, brandId, productChecksum);

        List<SyncOperation> operations = new ArrayList<>();
        operations.add(productResult.operation());
        record(syncRunId, "PRODUCT", snapshot.erpProductId(), productResult.operation(), productChecksum, snapshot.sourceRevision());

        List<CatalogSkuSnapshot> orderedSkus = snapshot.skus().stream()
            .sorted(Comparator.comparing(CatalogSkuSnapshot::erpSkuId))
            .toList();

        for (CatalogSkuSnapshot sku : orderedSkus) {
            lock("sku:" + sku.erpSkuId());
            String skuChecksum = CatalogSnapshotChecksum.sku(sku);
            SyncOperation operation = applySku(syncRunId, productResult.productId(), sku, skuChecksum);
            operations.add(operation);
            record(syncRunId, "SKU", sku.erpSkuId(), operation, skuChecksum, sku.sourceRevision());
        }

        if (operations.stream().anyMatch(operation ->
            operation == SyncOperation.CREATE || operation == SyncOperation.UPDATE)) {
            searchOutbox.enqueue(productResult.productId());
        }

        return new ProjectionOutcome(List.copyOf(operations));
    }

    private ProductResult applyProduct(
        ExistingProduct existing,
        CatalogProductSnapshot snapshot,
        Long brandId,
        String checksum
    ) {
        if (existing == null) {
            Long id = jdbc.queryForObject("""
                insert into catalog_products(
                    erp_product_id, slug, brand_id, name, description,
                    is_active, publication_status, published_at,
                    external_version, source_revision, sync_checksum,
                    erp_updated_at, synced_at
                )
                values (?, ?, ?, ?, null, ?, 'DRAFT', null, ?, ?, ?, ?, now())
                returning id
                """,
                Long.class,
                snapshot.erpProductId(),
                CatalogSnapshotChecksum.slug(snapshot.name(), snapshot.erpProductId()),
                brandId,
                snapshot.name(),
                snapshot.active(),
                snapshot.externalVersion(),
                snapshot.sourceRevision(),
                checksum,
                timestamp(snapshot.sourceUpdatedAt())
            );
            return new ProductResult(requireId(id), SyncOperation.CREATE);
        }

        if (snapshot.sourceRevision() < existing.sourceRevision()) {
            return new ProductResult(existing.id(), SyncOperation.STALE);
        }

        if (snapshot.sourceRevision() == existing.sourceRevision()
            && existing.checksum() != null
            && !Objects.equals(existing.checksum(), checksum)) {
            throw new CatalogSyncException(
                "Conflicting product payload for revision " + snapshot.sourceRevision()
                    + " and ERP product " + snapshot.erpProductId()
            );
        }

        boolean contentChanged = !Objects.equals(existing.checksum(), checksum);
        SyncOperation operation = contentChanged ? SyncOperation.UPDATE : SyncOperation.UNCHANGED;

        jdbc.update("""
            update catalog_products
            set brand_id = ?,
                name = ?,
                is_active = ?,
                external_version = ?,
                source_revision = ?,
                sync_checksum = ?,
                erp_updated_at = ?,
                synced_at = now(),
                updated_at = case when ? then now() else updated_at end
            where id = ?
            """,
            brandId,
            snapshot.name(),
            snapshot.active(),
            snapshot.externalVersion(),
            snapshot.sourceRevision(),
            checksum,
            timestamp(snapshot.sourceUpdatedAt()),
            contentChanged,
            existing.id()
        );

        return new ProductResult(existing.id(), operation);
    }

    private SyncOperation applySku(long syncRunId, long productId, CatalogSkuSnapshot snapshot, String checksum) {
        ExistingSku existing = findSku(snapshot.erpSkuId());

        if (existing == null) {
            jdbc.update("""
                insert into catalog_skus(
                    product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                    currency, vat_rate, public_price, compare_at_price, stock_quantity,
                    is_active, external_version, source_revision, sync_checksum,
                    erp_updated_at, synced_at
                )
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                """,
                productId,
                snapshot.erpSkuId(),
                snapshot.skuCode(),
                snapshot.variantKey(),
                snapshot.barcode(),
                snapshot.unit(),
                snapshot.currency(),
                snapshot.vatRate(),
                snapshot.publicPrice(),
                snapshot.compareAtPrice(),
                snapshot.stockQuantity(),
                snapshot.active(),
                snapshot.externalVersion(),
                snapshot.sourceRevision(),
                checksum,
                timestamp(snapshot.sourceUpdatedAt())
            );
            anomalies.record(CatalogAnomalyRecorder.Source.ERP_SYNC, syncRunId, new CatalogAnomalyRecorder.Change(
                null, snapshot.erpSkuId(), null, snapshot.publicPrice(), null, snapshot.stockQuantity(),
                snapshot.reportedNegativeStock(), false, snapshot.active(), true));
            return SyncOperation.CREATE;
        }

        if (existing.productId() != productId) {
            throw new CatalogSyncException(
                "ERP SKU " + snapshot.erpSkuId() + " is already attached to a different product."
            );
        }

        if (snapshot.sourceRevision() < existing.sourceRevision()) {
            return SyncOperation.STALE;
        }

        if (snapshot.sourceRevision() == existing.sourceRevision()
            && existing.checksum() != null
            && !Objects.equals(existing.checksum(), checksum)) {
            throw new CatalogSyncException(
                "Conflicting SKU payload for revision " + snapshot.sourceRevision()
                    + " and ERP SKU " + snapshot.erpSkuId()
            );
        }

        boolean contentChanged = !Objects.equals(existing.checksum(), checksum);
        SyncOperation operation = contentChanged ? SyncOperation.UPDATE : SyncOperation.UNCHANGED;

        jdbc.update("""
            update catalog_skus
            set sku_code = ?,
                source_kind = 'ERP',
                variant_key = ?,
                barcode = ?,
                unit = ?,
                currency = ?,
                vat_rate = ?,
                public_price = ?,
                compare_at_price = ?,
                stock_quantity = ?,
                is_active = ?,
                external_version = ?,
                source_revision = ?,
                sync_checksum = ?,
                erp_updated_at = ?,
                synced_at = now(),
                updated_at = case when ? then now() else updated_at end
            where id = ?
            """,
            snapshot.skuCode(),
            snapshot.variantKey(),
            snapshot.barcode(),
            snapshot.unit(),
            snapshot.currency(),
            snapshot.vatRate(),
            snapshot.publicPrice(),
            snapshot.compareAtPrice(),
            snapshot.stockQuantity(),
            snapshot.active(),
            snapshot.externalVersion(),
            snapshot.sourceRevision(),
            checksum,
            timestamp(snapshot.sourceUpdatedAt()),
            contentChanged,
            existing.id()
        );

        if (contentChanged) {
            anomalies.record(CatalogAnomalyRecorder.Source.ERP_SYNC, syncRunId, new CatalogAnomalyRecorder.Change(
                existing.id(), null, existing.publicPrice(), snapshot.publicPrice(), existing.stockQuantity(),
                snapshot.stockQuantity(), snapshot.reportedNegativeStock(), existing.active(), snapshot.active(), false));
        }

        return operation;
    }

    private Long upsertBrand(CatalogBrandSnapshot brand) {
        if (brand == null) {
            return null;
        }

        lock("brand:" + brand.externalId());
        Long id = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id, is_active, updated_at)
            values (?, ?, ?, true, now())
            on conflict (erp_external_id)
            do update set name = excluded.name, is_active = true, updated_at = now()
            returning id
            """,
            Long.class,
            CatalogSnapshotChecksum.slug(brand.name(), brand.externalId()),
            brand.name(),
            brand.externalId()
        );
        return requireId(id);
    }

    private ExistingProduct findProduct(String externalId) {
        List<ExistingProduct> rows = jdbc.query("""
            select id, source_revision, sync_checksum
            from catalog_products
            where erp_product_id = ?
            for update
            """,
            (rs, rowNum) -> new ExistingProduct(
                rs.getLong("id"),
                rs.getLong("source_revision"),
                rs.getString("sync_checksum")
            ),
            externalId
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private ExistingSku findSku(String externalId) {
        List<ExistingSku> rows = jdbc.query("""
            select id, product_id, source_revision, sync_checksum, public_price, stock_quantity, is_active
            from catalog_skus
            where erp_sku_id = ?
            for update
            """,
            (rs, rowNum) -> new ExistingSku(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getLong("source_revision"),
                rs.getString("sync_checksum"),
                rs.getBigDecimal("public_price"),
                rs.getBigDecimal("stock_quantity"),
                rs.getBoolean("is_active")
            ),
            externalId
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void record(
        long runId,
        String entityType,
        String externalId,
        SyncOperation operation,
        String checksum,
        long revision
    ) {
        jdbc.update("""
            insert into catalog_sync_records(
                sync_run_id, entity_type, external_id, operation, checksum, source_revision, processed_at
            )
            values (?, ?, ?, ?, ?, ?, now())
            on conflict (sync_run_id, entity_type, external_id)
            do update set
                operation = excluded.operation,
                checksum = excluded.checksum,
                source_revision = excluded.source_revision,
                error_message = null,
                processed_at = now()
            """,
            runId,
            entityType,
            externalId,
            operation.name(),
            checksum,
            revision
        );
    }

    private void lock(String key) {
        jdbc.query(
            "select pg_advisory_xact_lock(hashtextextended(?, 0))",
            statement -> statement.setString(1, key),
            (ResultSetExtractor<Void>) resultSet -> null
        );
    }

    private static OffsetDateTime timestamp(java.time.Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new CatalogSyncException("Database did not return an entity id.");
        }
        return id;
    }

    private record ExistingProduct(long id, long sourceRevision, String checksum) {}
    private record ExistingSku(
        long id, long productId, long sourceRevision, String checksum,
        java.math.BigDecimal publicPrice, java.math.BigDecimal stockQuantity, boolean active
    ) {}
    private record ProductResult(long productId, SyncOperation operation) {}
}
