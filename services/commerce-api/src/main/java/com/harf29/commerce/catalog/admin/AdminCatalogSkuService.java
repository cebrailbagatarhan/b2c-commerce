package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.AdminCatalogService.Filter;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * SKU-level view of the filtered catalog (N24 K4): a paginated list with real totals and a streaming
 * export of every matching SKU. Product filters come from {@link AdminCatalogService#buildFilter}, so
 * the list, the export and the product screen always agree on what "filtered" means.
 *
 * <p>For the barcode and stock checks the SKU rows are narrowed to the SKUs that actually have the
 * problem (a product with one good and one barcode-less SKU lists only the barcode-less one). All other
 * checks are product level and list every SKU of the matching products.
 *
 * <p>Pagination is by SKU id (stable, unique): either {@code page} (offset) or {@code after} (keyset,
 * cheap for deep pages). Both report the exact total.
 */
@Service
public class AdminCatalogSkuService {
    public static final int MAX_PAGE_SIZE = 100;
    private static final int FETCH_SIZE = 1000;

    private final JdbcTemplate jdbc;
    private final AdminCatalogService catalog;
    private final StaffAuditRepository audit;
    private final TransactionTemplate snapshot;
    private final long maxExportRows;
    private final long syncExportRows;

    public AdminCatalogSkuService(
        JdbcTemplate jdbc,
        AdminCatalogService catalog,
        StaffAuditRepository audit,
        PlatformTransactionManager transactionManager,
        @Value("${catalog.export.max-skus:250000}") long maxExportRows,
        @Value("${catalog.export.sync-max-skus:20000}") long syncExportRows
    ) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.audit = audit;
        this.maxExportRows = Math.max(1, maxExportRows);
        this.syncExportRows = Math.max(1, Math.min(syncExportRows, this.maxExportRows));
        // One REPEATABLE READ snapshot for the whole stream: the file is internally consistent and the
        // pre-check count equals the number of rows written unless the export is cut off.
        this.snapshot = new TransactionTemplate(transactionManager);
        this.snapshot.setReadOnly(true);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public long maxExportRows() {
        return maxExportRows;
    }

    /** Largest result that may be streamed inside the request; bigger ones need the background export job. */
    public long syncExportRows() {
        return syncExportRows;
    }

    // ---- list ------------------------------------------------------------------------------

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SkuPage list(
        String query, String source, String publication, String category, String quality,
        int page, int size, Long after
    ) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > MAX_PAGE_SIZE || (after != null && after < 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz sayfalama.");
        }
        Query q = query(query, source, publication, category, quality);
        Long total = jdbc.queryForObject(q.countSql(), Long.class, q.args().toArray());
        List<Object> args = new ArrayList<>(q.args());
        StringBuilder keys = new StringBuilder("select s.id ").append(Query.BASE).append(q.where());
        if (after != null) {
            keys.append(" and s.id > ?");
            args.add(after);
        }
        keys.append(" order by s.id limit ?");
        args.add(size + 1);
        if (after == null && page > 0) {
            keys.append(" offset ?");
            args.add((long) page * size);
        }
        // Keys first, details (category lookup, option labels, duplicate check) only for the page rows.
        String sql = SELECT + "from (" + keys + ") k join catalog_skus s on s.id = k.id " + Query.DETAIL_JOINS + " order by s.id";
        List<SkuRow> rows = jdbc.query(sql, MAPPER, args.toArray());
        boolean more = rows.size() > size;
        List<SkuRow> items = more ? rows.subList(0, size) : rows;
        Long next = more && !items.isEmpty() ? items.getLast().skuId() : null;
        return new SkuPage(List.copyOf(items), total == null ? 0 : total, page, size, next);
    }

    /** All SKUs of one product (paginated, optional text search over SKU, barcode and variant). */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SkuPage productSkus(long productId, String text, int page, int size) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz sayfalama.");
        }
        Integer exists = jdbc.queryForObject("select count(*) from catalog_products where id = ?", Integer.class, productId);
        if (exists == null || exists == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
        String needle = text == null ? "" : text.trim();
        if (needle.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arama en fazla 200 karakter olabilir.");
        List<Object> args = new ArrayList<>();
        args.add(productId);
        String where = " where s.product_id = ?";
        if (!needle.isEmpty()) {
            String like = "%" + needle.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            where += " and (s.sku_code ilike ? escape '!' or s.barcode ilike ? escape '!' or s.variant_key ilike ? escape '!')";
            args.add(like); args.add(like); args.add(like);
        }
        String from = FROM + where;
        Long total = jdbc.queryForObject("select count(*) " + from, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        List<SkuRow> items = jdbc.query(SELECT + from + " order by s.is_active desc, s.id limit ? offset ?", MAPPER, args.toArray());
        return new SkuPage(items, total == null ? 0 : total, page, size, null);
    }

    // ---- export ----------------------------------------------------------------------------

    /**
     * Counts the rows an export would contain and rejects it up front when it would exceed the limit, so
     * a truncated file is never produced silently. Also writes the audit record.
     */
    public ExportPlan planExport(
        long staffId, String format, String query, String source, String publication, String category, String quality
    ) {
        ExportPlan plan = plan(query, source, publication, category, quality);
        if (plan.rows() > syncExportRows) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Bu dışa aktarma " + plan.rows() + " SKU içeriyor; doğrudan indirme en fazla " + syncExportRows
                    + " SKU içindir. Arka planda hazırlanan dışa aktarmayı kullanın.");
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("format", format);
        metadata.put("rows", plan.rows());
        metadata.put("mode", "SYNC");
        metadata.put("filters", filtersMetadata(query, source, publication, category, quality));
        audit.record(staffId, "CATALOG_SKU_EXPORT", "CATALOG", "skus", metadata);
        return plan;
    }

    /**
     * Counts the rows an export of these filters would contain from one snapshot and rejects it (422) when it
     * exceeds {@code catalog.export.max-skus}. No audit record; the caller decides which mode runs.
     */
    public ExportPlan plan(String query, String source, String publication, String category, String quality) {
        Query q = query(query, source, publication, category, quality);
        Long total = snapshot.execute(status ->
            jdbc.queryForObject(q.countSql(), Long.class, q.args().toArray()));
        long rows = total == null ? 0 : total;
        if (rows > maxExportRows) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Dışa aktarma en fazla " + maxExportRows + " SKU'dur (" + rows + " eşleşme). Filtreleri daraltın; eksik dosya üretilmedi.");
        }
        return new ExportPlan(q, rows);
    }

    static Map<String, Object> filtersMetadata(String query, String source, String publication, String category, String quality) {
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("q", query == null ? "" : query.trim());
        filters.put("source", source);
        filters.put("publication", publication);
        filters.put("category", category == null ? "" : category);
        filters.put("quality", quality);
        return filters;
    }

    /** Streams every matching SKU through {@code sink}, in SKU id order, from one snapshot. */
    public long stream(ExportPlan plan, Consumer<SkuRow> sink) {
        Long written = snapshot.execute(status -> {
            long[] count = {0};
            jdbc.query(connection -> {
                PreparedStatement statement = connection.prepareStatement(
                    SELECT + Query.BASE_WITH_DETAILS + plan.query().where() + " order by s.id limit " + (maxExportRows + 1),
                    ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
                statement.setFetchSize(FETCH_SIZE);
                List<Object> args = plan.query().args();
                for (int i = 0; i < args.size(); i++) statement.setObject(i + 1, args.get(i));
                return statement;
            }, rs -> {
                if (count[0] >= maxExportRows) return; // hard stop; planExport already rejected larger sets
                sink.accept(MAPPER_ROW(rs));
                count[0]++;
            });
            return count[0];
        });
        return written == null ? 0 : written;
    }

    // ---- query building --------------------------------------------------------------------

    private Query query(String query, String source, String publication, String category, String quality) {
        // Barcode and stock checks are decided per SKU; every other check is a property of the product.
        boolean skuLevel = List.of("MISSING_BARCODE", "DUPLICATE_BARCODE", "NO_STOCK", "NO_STOCK_ACTIVE").contains(quality);
        String text = query == null ? "" : query.trim();
        // The free-text search is applied per SKU below (a SKU code/barcode narrows to that SKU), so the
        // product filter is built without it; buildFilter still validates the rest.
        Filter filter = catalog.buildFilter("", source, publication, category, skuLevel ? "ALL" : quality);
        if (text.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arama en fazla 200 karakter olabilir.");
        String base = filter.derived()
            ? "(" + AdminCatalogService.productSql() + ")"
            : "catalog_products";
        String skuPredicate = switch (quality) {
            case "MISSING_BARCODE" -> " and nullif(trim(s.barcode), '') is null";
            case "DUPLICATE_BARCODE" -> " and nullif(trim(s.barcode), '') is not null"
                + " and exists (select 1 from catalog_skus o where o.barcode = s.barcode and o.id <> s.id)";
            case "NO_STOCK" -> " and (not s.is_active or s.stock_quantity <= 0)";
            case "NO_STOCK_ACTIVE" -> " and p.is_active and (not s.is_active or s.stock_quantity <= 0)";
            default -> "";
        };
        List<Object> args = new ArrayList<>();
        String textPredicate = "";
        if (!text.isEmpty()) {
            // A product-level hit (name, address, brand, category) lists all of its SKUs; a code hit only that SKU.
            String like = "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            textPredicate = """
                 and (p.name ilike ? escape '!' or p.slug ilike ? escape '!' or b.name ilike ? escape '!'
                      or s.sku_code ilike ? escape '!' or s.barcode ilike ? escape '!'
                      or exists (select 1 from catalog_product_categories qc join catalog_categories qcc on qcc.id = qc.category_id
                                 where qc.product_id = p.id and qcc.name ilike ? escape '!'))
                """;
            for (int i = 0; i < 6; i++) args.add(like);
        }
        // Filter.where() always starts with "where true", so its conditions can be embedded as a semi-join;
        // when it is only that (no product filter at all) the semi-join is skipped altogether.
        boolean everyProduct = filter.where().equals(" where true");
        if (!everyProduct) args.addAll(filter.args());
        String where = " where true" + textPredicate
            + (everyProduct ? "" : " and s.product_id in (select r.id from " + base + " r" + filter.where() + ")")
            + skuPredicate;
        return new Query(where, List.copyOf(args));
    }

    /** {@code where} is a complete where clause over the aliases s (sku), p (product) and b (brand). */
    record Query(String where, List<Object> args) {
        static final String BASE = """
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            left join catalog_brands b on b.id = p.brand_id
            """;
        static final String DETAIL_JOINS = """
            join catalog_products p on p.id = s.product_id
            left join catalog_brands b on b.id = p.brand_id
            left join lateral (
                select c.name from catalog_product_categories pc join catalog_categories c on c.id = pc.category_id
                where pc.product_id = p.id and pc.is_primary order by pc.sort_order, c.id limit 1
            ) cat on true
            """;
        static final String BASE_WITH_DETAILS = "from catalog_skus s " + DETAIL_JOINS;

        String countSql() {
            return "select count(*) " + BASE + where;
        }
    }

    /** Opaque to callers: produced by {@link #planExport} and consumed by {@link #stream}. */
    public record ExportPlan(Query query, long rows) {}

    private static final String SELECT = """
        select s.id as sku_id, s.product_id, p.name as product_name, p.slug as product_slug,
               p.source_kind as product_source, s.source_kind as sku_source,
               p.publication_status, p.is_active as product_active,
               b.name as brand_name, cat.name as category_name,
               s.sku_code, s.barcode, s.variant_key, s.unit, s.sale_unit, s.package_quantity, s.public_price, s.vat_rate, s.stock_quantity,
               s.is_active as sku_active, s.updated_at,
               (select string_agg(a.name || ': ' || o.label, ', ' order by a.sort_order, a.id)
                  from catalog_sku_option_values sov
                  join catalog_attributes a on a.id = sov.attribute_id
                  join catalog_attribute_options o on o.id = sov.option_id
                 where sov.sku_id = s.id) as options,
               nullif(trim(s.barcode), '') is null as missing_barcode,
               (nullif(trim(s.barcode), '') is not null
                and exists (select 1 from catalog_skus o where o.barcode = s.barcode and o.id <> s.id)) as duplicate_barcode,
               (not s.is_active or s.stock_quantity <= 0) as no_stock
        """;
    private static final String FROM = Query.BASE_WITH_DETAILS;

    private static SkuRow MAPPER_ROW(ResultSet rs) throws SQLException {
        return new SkuRow(
            rs.getLong("sku_id"), rs.getLong("product_id"), rs.getString("product_name"), rs.getString("product_slug"),
            rs.getString("product_source"), rs.getString("sku_source"), rs.getString("publication_status"),
            rs.getBoolean("product_active"), rs.getString("brand_name"), rs.getString("category_name"),
            rs.getString("sku_code"), rs.getString("barcode"), rs.getString("variant_key"), rs.getString("unit"),
            rs.getString("sale_unit"), rs.getBigDecimal("package_quantity"),
            rs.getBigDecimal("public_price"), rs.getBigDecimal("vat_rate"), rs.getBigDecimal("stock_quantity"),
            rs.getBoolean("sku_active"), rs.getObject("updated_at", OffsetDateTime.class), rs.getString("options"),
            rs.getBoolean("missing_barcode"), rs.getBoolean("duplicate_barcode"), rs.getBoolean("no_stock")
        );
    }

    private static final RowMapper<SkuRow> MAPPER = (rs, rowNum) -> MAPPER_ROW(rs);

    public record SkuRow(
        long skuId, long productId, String productName, String productSlug,
        String productSource, String skuSource, String publicationStatus, boolean productActive,
        String brandName, String categoryName,
        String skuCode, String barcode, String variantKey, String unit,
        String saleUnit, BigDecimal packageQuantity,
        BigDecimal publicPrice, BigDecimal vatRate, BigDecimal stockQuantity,
        boolean active, OffsetDateTime updatedAt, String options,
        boolean missingBarcode, boolean duplicateBarcode, boolean noStock
    ) {}

    /** {@code nextAfter} is the id to pass as {@code after} for the next keyset page, null on the last page. */
    public record SkuPage(List<SkuRow> items, long total, int page, int size, Long nextAfter) {}
}
