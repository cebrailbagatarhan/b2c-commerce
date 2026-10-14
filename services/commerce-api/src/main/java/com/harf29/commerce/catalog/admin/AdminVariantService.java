package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.anomaly.CatalogAnomalyRecorder;
import com.harf29.commerce.catalog.cache.CatalogCacheInvalidationCoordinator;
import com.harf29.commerce.search.SearchIndexOutboxRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminVariantService {
    private final JdbcTemplate jdbc;
    private final SearchIndexOutboxRepository search;
    private final CatalogCacheInvalidationCoordinator cache;
    private final StaffAuditRepository audit;
    private final CatalogAnomalyRecorder anomalies;

    public AdminVariantService(JdbcTemplate jdbc, SearchIndexOutboxRepository search,
                               CatalogCacheInvalidationCoordinator cache, StaffAuditRepository audit,
                               CatalogAnomalyRecorder anomalies) {
        this.jdbc = jdbc; this.search = search; this.cache = cache; this.audit = audit; this.anomalies = anomalies;
    }

    public record Product(long id, String name, String sourceKind) {}
    public record Variant(long id, long version, String sourceKind, String variantKey, String options,
                          String skuCode, String barcode, String unit, BigDecimal publicPrice,
                          BigDecimal stockQuantity, BigDecimal vatRate, boolean active,
                          String saleUnit, BigDecimal packageQuantity) {}
    public record Page(Product product, List<Variant> items, long total, int page, int size) {}
    public record Edit(Long version, String skuCode, String barcode, BigDecimal publicPrice,
                       BigDecimal stockQuantity, BigDecimal vatRate, Boolean active,
                       String saleUnit, BigDecimal packageQuantity) {
        /** Pre-unit-policy shape: the sale unit and package quantity stay as they are. */
        public Edit(Long version, String skuCode, String barcode, BigDecimal publicPrice,
                    BigDecimal stockQuantity, BigDecimal vatRate, Boolean active) {
            this(version, skuCode, barcode, publicPrice, stockQuantity, vatRate, active, null, null);
        }
    }

    private static final String SELECT = """
        select s.*, coalesce((
            select string_agg(a.name || ': ' || o.label, ', ' order by a.sort_order, a.id)
            from catalog_sku_option_values v
            join catalog_attributes a on a.id = v.attribute_id
            join catalog_attribute_options o on o.id = v.option_id
            where v.sku_id = s.id
        ), '') as options
        from catalog_skus s
        """;
    private static final RowMapper<Variant> MAPPER = (rs, n) -> new Variant(
        rs.getLong("id"), rs.getLong("management_version"), rs.getString("source_kind"),
        rs.getString("variant_key"), rs.getString("options"), rs.getString("sku_code"),
        rs.getString("barcode"), rs.getString("unit"), rs.getBigDecimal("public_price"),
        rs.getBigDecimal("stock_quantity"), rs.getBigDecimal("vat_rate"), rs.getBoolean("is_active"),
        rs.getString("sale_unit"), rs.getBigDecimal("package_quantity"));

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(long productId, String query, String state, int page, int size) {
        Product product = product(productId, false);
        if (query == null || query.length() > 200 || !List.of("ALL", "ACTIVE", "INACTIVE").contains(state)
            || page < 0 || page > 1000000 || size < 1 || size > 100) throw bad("Geçersiz varyant filtresi.");
        String where = " where s.product_id = ?";
        List<Object> args = new ArrayList<>(List.of(productId));
        if (!query.isBlank()) {
            String term = "%" + query.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            where += " and (s.sku_code ilike ? escape '!' or s.barcode ilike ? escape '!' or s.variant_key ilike ? escape '!')";
            args.add(term); args.add(term); args.add(term);
        }
        if (!"ALL".equals(state)) { where += " and s.is_active = ?"; args.add("ACTIVE".equals(state)); }
        Long total = jdbc.queryForObject("select count(*) from catalog_skus s" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        List<Variant> items = jdbc.query(SELECT + where + " order by s.id limit ? offset ?", MAPPER, args.toArray());
        return new Page(product, items, total == null ? 0 : total, page, size);
    }

    @Transactional
    public Variant update(long staffId, long productId, long skuId, Edit input) {
        Product product = product(productId, true);
        Variant current = find(productId, skuId, true);
        if (!"ADMIN".equals(product.sourceKind()) || !"ADMIN".equals(current.sourceKind()))
            throw conflict("Netsis kaynaklı varyantın kod, fiyat, stok ve aktiflik alanları panelden değiştirilemez.");
        if (input == null || input.version() == null || input.version() < 0 || input.active() == null)
            throw bad("Varyant sürümü ve aktiflik bilgisi zorunludur.");
        if (input.version() != current.version())
            throw conflict("Varyant başka bir işlem tarafından değiştirildi. Güncel kaydı yükleyip yeniden düzenleyin.");
        String sku = AdminCatalogService.validSku(input.skuCode());
        String barcode = AdminCatalogService.validBarcode(input.barcode());
        BigDecimal price = input.publicPrice() == null ? null : decimal(input.publicPrice(), 2, new BigDecimal("999999999999.99"), "Satış fiyatı");
        BigDecimal stock = decimal(input.stockQuantity(), 3, new BigDecimal("99999999999.999"), "Stok");
        BigDecimal vat = decimal(input.vatRate(), 2, new BigDecimal("100"), "KDV");
        SaleUnit unit = input.saleUnit() == null ? SaleUnit.parse(current.saleUnit()) : SaleUnit.parse(input.saleUnit());
        boolean unitChanged = !unit.name().equals(current.saleUnit());
        if (unitChanged && unit.packaged() && input.packageQuantity() == null)
            throw bad("Paket birimine geçerken paket adedini de girin.");
        BigDecimal packageQuantity = input.packageQuantity() == null && !unitChanged
            ? current.packageQuantity() : unit.packageQuantity(input.packageQuantity());
        BarcodePackageGuard.check(jdbc, barcode, unit, packageQuantity, skuId);
        jdbc.update("""
            update catalog_skus set sku_code = ?, barcode = ?, public_price = ?, stock_quantity = ?,
                vat_rate = ?, is_active = ?, sale_unit = ?, package_quantity = ?, updated_at = now()
            where id = ? and product_id = ?
            """, sku, barcode, price, stock, vat, input.active(), unit.name(), packageQuantity, skuId, productId);
        jdbc.update("update catalog_products set updated_at = now() where id = ?", productId);
        anomalies.record(CatalogAnomalyRecorder.Source.ADMIN_EDIT, null, new CatalogAnomalyRecorder.Change(
            skuId, null, current.publicPrice(), price, current.stockQuantity(), stock, null,
            current.active(), input.active(), false));
        search.enqueue(productId);
        cache.invalidateAfterCommit();
        Variant updated = find(productId, skuId, false);
        audit.record(staffId, "CATALOG_VARIANT_UPDATE", "CATALOG_SKU", String.valueOf(skuId),
            Map.of("productId", productId, "version", updated.version(), "active", updated.active(),
                "saleUnit", updated.saleUnit(), "packageQuantity", updated.packageQuantity().toPlainString()));
        return updated;
    }

    @Transactional(readOnly = true)
    public Variant detail(long productId, long skuId) { return find(productId, skuId, false); }

    private Product product(long productId, boolean lock) {
        return jdbc.query("select id,name,source_kind from catalog_products where id = ?" + (lock ? " for update" : ""),
            (rs, n) -> new Product(rs.getLong("id"), rs.getString("name"), rs.getString("source_kind")), productId)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı."));
    }
    private Variant find(long productId, long skuId, boolean lock) {
        return jdbc.query(SELECT + " where s.product_id = ? and s.id = ?" + (lock ? " for update of s" : ""),
            MAPPER, productId, skuId).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu ürüne ait varyant bulunamadı."));
    }
    static BigDecimal decimal(BigDecimal value, int scale, BigDecimal max, String field) {
        if (value == null || value.signum() < 0 || value.compareTo(max) > 0)
            throw bad(field + " izin verilen aralıkta olmalı.");
        try { return value.setScale(scale, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException error) { throw bad(field + " en fazla " + scale + " ondalık basamak içerebilir."); }
    }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
}
