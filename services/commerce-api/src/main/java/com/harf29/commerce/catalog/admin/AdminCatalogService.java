package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.cache.CatalogCacheInvalidationCoordinator;
import com.harf29.commerce.search.SearchIndexOutboxRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.ArrayList;
import org.springframework.jdbc.core.RowMapper;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminCatalogService {
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final Pattern SKU = Pattern.compile("^[A-Za-z0-9._/-]{2,96}$");

    private final JdbcTemplate jdbc;
    private final CatalogCacheInvalidationCoordinator cache;
    private final SearchIndexOutboxRepository search;
    private final StaffAuditRepository audit;
    private final com.harf29.commerce.anomaly.CatalogAnomalyRecorder anomalies;

    public AdminCatalogService(
        JdbcTemplate jdbc,
        CatalogCacheInvalidationCoordinator cache,
        SearchIndexOutboxRepository search,
        StaffAuditRepository audit,
        com.harf29.commerce.anomaly.CatalogAnomalyRecorder anomalies
    ) {
        this.anomalies = anomalies;
        this.jdbc = jdbc;
        this.cache = cache;
        this.search = search;
        this.audit = audit;
    }

    /** Product names longer than this are flagged by the "LONG_NAME" quality filter. */
    public static final int LONG_NAME_THRESHOLD = 120;

    private static final String PRODUCT_SQL = """
            select p.id,
                   p.source_kind,
                   p.erp_product_id,
                   p.slug,
                   p.name,
                   p.description,
                   p.is_active,
                   p.publication_status,
                   p.published_at,
                   b.name as brand_name,
                   c.slug as category_slug,
                   c.name as category_name,
                   sku.sku_code,
                   sku.barcode,
                   sku.public_price,
                   sku.stock_quantity,
                   sku.vat_rate,
                   sku.id as primary_sku_id,
                   sku.management_version as primary_sku_version,
                   sku.sale_unit,
                   sku.package_quantity,
                   coalesce(media.images, 0) as image_count,
                   coalesce(media.videos, 0) as video_count,
                   p.updated_at,
                   (select count(*) from catalog_skus s where s.product_id = p.id) as sku_count,
                   exists (select 1 from catalog_skus s where s.product_id = p.id and nullif(trim(s.barcode), '') is null) as missing_barcode,
                   exists (select 1 from catalog_skus s join catalog_skus other on other.barcode = s.barcode and other.id <> s.id
                           where s.product_id = p.id and nullif(trim(s.barcode), '') is not null) as duplicate_barcode,
                   not exists (select 1 from catalog_skus s where s.product_id = p.id and s.is_active and s.stock_quantity > 0) as no_stock,
                   not exists (select 1 from catalog_media_assets m where m.product_id = p.id and m.media_kind = 'IMAGE')
                     and not exists (select 1 from catalog_product_images i where i.product_id = p.id
                                     or i.sku_id in (select s.id from catalog_skus s where s.product_id = p.id)) as missing_image,
                   -- V41: a required attribute (own category or an ancestor) has no value on the product and is
                   -- not provided as a variant option by any of its SKUs. The first exists() is an uncorrelated
                   -- init plan, so the rest costs nothing while no category defines a required attribute.
                   (exists (select 1 from catalog_category_required_attributes)
                    and exists (
                        with recursive cats(id, parent_id) as (
                            select c.id, c.parent_id from catalog_product_categories pc
                            join catalog_categories c on c.id = pc.category_id where pc.product_id = p.id
                            union
                            select c.id, c.parent_id from catalog_categories c join cats on c.id = cats.parent_id
                        )
                        select 1 from cats join catalog_category_required_attributes ra on ra.category_id = cats.id
                        where not exists (select 1 from catalog_product_attribute_values v
                                          where v.product_id = p.id and v.attribute_id = ra.attribute_id
                                            and nullif(trim(v.value_text), '') is not null)
                          and not exists (select 1 from catalog_sku_option_values sov
                                          join catalog_skus s on s.id = sov.sku_id
                                          where s.product_id = p.id and sov.attribute_id = ra.attribute_id)
                    )) as missing_required_attribute
            from catalog_products p
            left join catalog_brands b on b.id = p.brand_id
            left join lateral (
                select c.slug, c.name
                from catalog_product_categories pc
                join catalog_categories c on c.id = pc.category_id
                where pc.product_id = p.id and pc.is_primary = true
                order by pc.sort_order, c.id
                limit 1
            ) c on true
            left join lateral (
                select s.id, s.management_version, s.sale_unit, s.package_quantity,
                       s.sku_code, s.barcode, s.public_price, s.stock_quantity, s.vat_rate
                from catalog_skus s
                where s.product_id = p.id
                order by s.is_active desc, s.id
                limit 1
            ) sku on true
            left join lateral (
                select count(*) filter (where m.media_kind = 'IMAGE') as images,
                       count(*) filter (where m.media_kind = 'VIDEO') as videos
                from catalog_media_assets m
                where m.product_id = p.id
            ) media on true
            """;
    private static final RowMapper<ProductRow> PRODUCT_MAPPER = (rs, rowNum) -> new ProductRow(
                rs.getLong("id"),
                rs.getString("source_kind"),
                rs.getString("erp_product_id"),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("is_active"),
                rs.getString("publication_status"),
                rs.getObject("published_at", OffsetDateTime.class),
                rs.getString("brand_name"),
                rs.getString("category_slug"),
                rs.getString("category_name"),
                rs.getString("sku_code"),
                rs.getString("barcode"),
                rs.getBigDecimal("public_price"),
                rs.getBigDecimal("stock_quantity"),
                rs.getBigDecimal("vat_rate"),
                rs.getInt("image_count"),
                rs.getInt("video_count"),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getInt("sku_count"),
                qualityIssues(rs),
                (Long) rs.getObject("primary_sku_id"),
                (Long) rs.getObject("primary_sku_version"),
                rs.getString("sale_unit"),
                rs.getBigDecimal("package_quantity")
            );

    public List<ProductRow> products(int limit) {
        return jdbc.query(PRODUCT_SQL + " order by p.updated_at desc, p.id desc limit ?",
            PRODUCT_MAPPER, Math.max(1, Math.min(limit, 500)));
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ProductPage search(String query, String source, String publication, String category, String quality, int page, int size) {
        return searchRows(query, source, publication, category, quality, page, size, 100);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ProductPage export(String query, String source, String publication, String category, String quality) {
        ProductPage result = searchRows(query, source, publication, category, quality, 0, 5000, 5000);
        if (result.total() > 5000) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Dışa aktarma en fazla 5000 üründür. Filtreleri daraltın; eksik dosya üretilmedi.");
        return result;
    }

    private ProductPage searchRows(String query, String source, String publication, String category, String quality, int page, int size, int maxSize) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > maxSize) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz sayfalama.");
        }
        Filter filter = buildFilter(query, source, publication, category, quality);
        List<Object> args = new ArrayList<>(filter.args());
        String from = " from (" + PRODUCT_SQL + ") r" + filter.where();
        // The total only needs the derived data-quality columns when a quality check is applied; otherwise a
        // plain product+brand relation is enough (about 20x cheaper on a 100k-product catalog).
        String countFrom = filter.quality()
            ? from
            : " from (select p.*, b.name as brand_name from catalog_products p left join catalog_brands b on b.id = p.brand_id) r" + filter.where();
        Long total = jdbc.queryForObject("select count(*)" + countFrom, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        List<ProductRow> items = jdbc.query("select r.*" + from + " order by r.updated_at desc, r.id desc limit ? offset ?", PRODUCT_MAPPER, args.toArray());
        return new ProductPage(items, total == null ? 0 : total, page, size);
    }

    /**
     * Where-clause over the product alias {@code r} (see {@link #PRODUCT_SQL}) plus its bind values. Shared by
     * the product list, the data-quality counts and the SKU-level list/export so all of them filter identically.
     * {@code derived} is false when only plain catalog_products columns are referenced, so a caller may use
     * {@code catalog_products r} instead of the (expensive) full product query; {@code quality} is true when a
     * data-quality check needs the derived columns of {@link #PRODUCT_SQL}.
     */
    record Filter(String where, List<Object> args, boolean derived, boolean quality) {}

    Filter buildFilter(String query, String source, String publication, String category, String quality) {
        String q = query == null ? "" : query.trim();
        if (q.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arama en fazla 200 karakter olabilir.");
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" where true");
        boolean derived = !"ALL".equals(quality);
        if (!q.isEmpty()) {
            derived = true; // brand_name comes from a join
            String like = "%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            where.append("""
                 and (r.name ilike ? escape '!' or r.slug ilike ? escape '!' or r.brand_name ilike ? escape '!'
                      or exists (select 1 from catalog_skus s where s.product_id = r.id
                                 and (s.sku_code ilike ? escape '!' or s.barcode ilike ? escape '!'))
                      or exists (select 1 from catalog_product_categories pc join catalog_categories c on c.id = pc.category_id
                                 where pc.product_id = r.id and c.name ilike ? escape '!'))
                """);
            for (int i = 0; i < 6; i++) args.add(like);
        }
        if (!"ALL".equals(source)) {
            if (!List.of("ERP", "ADMIN").contains(source)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz kaynak.");
            where.append(" and r.source_kind = ?"); args.add(source);
        }
        if (!"ALL".equals(publication)) {
            where.append(" and r.publication_status = ?"); args.add(publicationStatus(publication));
        }
        if (category != null && !category.isBlank()) {
            if (category.length() > 180) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz kategori.");
            where.append(" and exists (select 1 from catalog_product_categories pc join catalog_categories c on c.id = pc.category_id where pc.product_id = r.id and c.slug = ?)");
            args.add(category);
        }
        where.append(switch (quality) {
            case "ALL" -> "";
            case "MISSING_BARCODE" -> " and (r.missing_barcode or r.sku_count = 0)";
            case "DUPLICATE_BARCODE" -> " and r.duplicate_barcode";
            case "MISSING_IMAGE" -> " and r.missing_image";
            case "MISSING_DESCRIPTION" -> " and nullif(trim(r.description), '') is null";
            case "NO_STOCK" -> " and r.no_stock";
            case "MISSING_CATEGORY" -> " and not exists (select 1 from catalog_product_categories pc where pc.product_id = r.id)";
            case "MISSING_PRICE" -> " and not exists (select 1 from catalog_skus s where s.product_id = r.id and s.is_active and s.public_price > 0)";
            case "LONG_NAME" -> " and char_length(r.name) > " + LONG_NAME_THRESHOLD;
            case "NO_STOCK_ACTIVE" -> " and r.is_active and r.no_stock";
            case "MISSING_REQUIRED_ATTRIBUTE" -> " and r.missing_required_attribute";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz ürün kontrolü.");
        });
        return new Filter(where.toString(), List.copyOf(args), derived, !"ALL".equals(quality));
    }

    /** The full product query, for callers that need the derived data-quality columns. */
    static String productSql() {
        return PRODUCT_SQL;
    }

    public List<ProductCode> codes(long productId) {
        find(productId);
        return jdbc.query("""
            select id, sku_code, barcode, is_active, stock_quantity
            from catalog_skus where product_id = ? order by is_active desc, id limit 200
            """, (rs, row) -> new ProductCode(rs.getLong("id"), rs.getString("sku_code"), rs.getString("barcode"),
                rs.getBoolean("is_active"), rs.getBigDecimal("stock_quantity")), productId);
    }

    private static List<String> qualityIssues(java.sql.ResultSet rs) throws java.sql.SQLException {
        List<String> issues = new ArrayList<>();
        if (rs.getBoolean("missing_barcode") || rs.getInt("sku_count") == 0) issues.add("MISSING_BARCODE");
        if (rs.getBoolean("duplicate_barcode")) issues.add("DUPLICATE_BARCODE");
        if (rs.getBoolean("missing_image")) issues.add("MISSING_IMAGE");
        if (rs.getString("description") == null || rs.getString("description").isBlank()) issues.add("MISSING_DESCRIPTION");
        if (rs.getBoolean("no_stock")) issues.add("NO_STOCK");
        if (rs.getBoolean("missing_required_attribute")) issues.add("MISSING_REQUIRED_ATTRIBUTE");
        return List.copyOf(issues);
    }

    /** Active brands whose name or slug contains {@code q} (blank = first {@code limit} by name), for pickers. */
    public List<BrandRow> brands(String q, int limit) {
        String term = q == null ? "" : q.trim();
        if (term.length() > 100) term = term.substring(0, 100);
        String like = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return jdbc.query("""
            select id, slug, name
            from catalog_brands
            where is_active = true and (name ilike ? escape '!' or slug ilike ? escape '!')
            order by name, id
            limit ?
            """,
            (rs, rowNum) -> new BrandRow(rs.getLong("id"), rs.getString("slug"), rs.getString("name")),
            like, like, Math.max(1, Math.min(limit, 50)));
    }

    public List<CategoryRow> categories() {
        return jdbc.query("""
            select id, slug, name
            from catalog_categories
            where is_active = true
            order by sort_order, name, id
            """,
            (rs, rowNum) -> new CategoryRow(
                rs.getLong("id"),
                rs.getString("slug"),
                rs.getString("name")
            )
        );
    }

    @Transactional
    public ProductRow create(long staffId, ProductInput input) {
        return create(staffId, input, SaleUnit.ADET, BigDecimal.ONE.setScale(3));
    }

    /** New draft product with one default SKU in the given (already validated) sale unit and package quantity. */
    @Transactional
    public ProductRow create(long staffId, ProductInput input, SaleUnit unit, BigDecimal packageQuantity) {
        ProductInput value = validate(input, true);
        BigDecimal quantity = unit.packageQuantity(packageQuantity);
        long categoryId = categoryId(value.categorySlug());
        Long brandId = upsertBrand(value.brandName());
        BarcodePackageGuard.check(jdbc, emptyToNull(value.barcode()), unit, quantity, 0);

        Long productId = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description, is_active,
                publication_status, published_at, source_revision, source_kind,
                external_version, synced_at, updated_at
            )
            values (?, ?, ?, ?, ?, true, ?, ?, 0, 'ADMIN', 'admin-v1', now(), now())
            returning id
            """,
            Long.class,
            "ADMIN-" + UUID.randomUUID(),
            value.slug(),
            brandId,
            value.name(),
            emptyToNull(value.description()),
            value.published() ? "PUBLISHED" : "DRAFT",
            value.published() ? OffsetDateTime.now() : null
        );
        if (productId == null) throw new IllegalStateException("Product id was not returned.");

        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, productId, categoryId);

        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active,
                source_revision, external_version, synced_at, updated_at, source_kind,
                sale_unit, package_quantity
            )
            values (?, ?, ?, 'default', ?, 'AD', 'TRY', ?, ?, ?, true, 0, 'admin-v1', now(), now(), 'ADMIN', ?, ?)
            """,
            productId,
            "ADMIN-SKU-" + UUID.randomUUID(),
            value.skuCode(),
            emptyToNull(value.barcode()),
            value.vatRate(),
            value.publicPrice(),
            value.stockQuantity(),
            unit.name(),
            quantity
        );

        changed(productId);
        audit.record(staffId, "CATALOG_PRODUCT_CREATE", "CATALOG_PRODUCT", String.valueOf(productId),
            java.util.Map.of("slug", value.slug(), "skuCode", value.skuCode()));
        return find(productId);
    }

    @Transactional
    public ProductRow update(long staffId, long productId, ProductPatch patch) {
        ProductState existing = state(productId);
        if (patch == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Güncellenecek alan yok.");

        String name = patch.name() == null ? existing.name() : required(patch.name(), 320, "name");
        String description = patch.description() == null ? existing.description() : emptyToNull(patch.description());
        String slug = patch.slug() == null ? existing.slug() : validSlug(patch.slug());
        String status = patch.publicationStatus() == null
            ? existing.publicationStatus()
            : publicationStatus(patch.publicationStatus());
        boolean active = patch.active() == null ? existing.active() : patch.active();
        Long brandId = patch.brandName() == null ? existing.brandId() : upsertBrand(patch.brandName());

        OffsetDateTime publishedAt = "PUBLISHED".equals(status)
            ? (existing.publishedAt() == null ? OffsetDateTime.now() : existing.publishedAt())
            : null;

        jdbc.update("""
            update catalog_products
            set slug = ?, name = ?, description = ?, brand_id = ?, is_active = ?,
                publication_status = ?, published_at = ?, updated_at = now()
            where id = ?
            """,
            slug, name, description, brandId, active, status, publishedAt, productId
        );

        if (patch.categorySlug() != null) {
            long categoryId = categoryId(patch.categorySlug());
            jdbc.update("delete from catalog_product_categories where product_id = ?", productId);
            jdbc.update("""
                insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
                values (?, ?, 0, true)
                """, productId, categoryId);
        }

        if (
            patch.skuCode() != null || patch.barcode() != null || patch.publicPrice() != null
                || patch.stockQuantity() != null || patch.vatRate() != null
        ) {
            if (!"ADMIN".equals(existing.sourceKind())) {
                throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Netsis kaynaklı ürünün SKU/barkod/fiyat/stok alanı admin tarafından değiştirilemez."
                );
            }
            SkuState sku = skuState(productId);
            if (!"ADMIN".equals(sku.sourceKind()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Netsis kaynaklı SKU panelden değiştirilemez.");
            // The legacy form edits "the" SKU. With several variants that is ambiguous, so the
            // versioned variant API is the only path; a single SKU stays compatible without a version.
            Long skuCount = jdbc.queryForObject("select count(*) from catalog_skus where product_id = ?", Long.class, productId);
            if (patch.skuVersion() == null && skuCount != null && skuCount > 1)
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Bu ürünün birden fazla varyantı var. SKU, barkod, fiyat ve stok alanlarını Varyantlar ekranından düzenleyin.");
            if (patch.skuVersion() != null && patch.skuVersion() != sku.version())
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Varyant başka bir işlem tarafından değiştirildi. Güncel kaydı yükleyip yeniden düzenleyin.");
            String skuCode = patch.skuCode() == null ? sku.skuCode() : validSku(patch.skuCode());
            String barcode = patch.barcode() == null ? sku.barcode() : validBarcode(patch.barcode());
            BigDecimal price = patch.publicPrice() == null ? sku.publicPrice() : money(patch.publicPrice(), "publicPrice");
            BigDecimal stock = patch.stockQuantity() == null ? sku.stockQuantity() : stock(patch.stockQuantity());
            BigDecimal vat = patch.vatRate() == null ? sku.vatRate() : vat(patch.vatRate());
            BarcodePackageGuard.check(jdbc, barcode, SaleUnit.parse(sku.saleUnit()), sku.packageQuantity(), sku.id());
            jdbc.update("""
                update catalog_skus
                set sku_code = ?, barcode = ?, public_price = ?, stock_quantity = ?,
                    vat_rate = ?, updated_at = now()
                where id = ?
                """, skuCode, barcode, price, stock, vat, sku.id());
            anomalies.record(com.harf29.commerce.anomaly.CatalogAnomalyRecorder.Source.ADMIN_EDIT, null,
                new com.harf29.commerce.anomaly.CatalogAnomalyRecorder.Change(sku.id(), null, sku.publicPrice(), price,
                    sku.stockQuantity(), stock, null, true, true, false));
        }

        changed(productId);
        audit.record(staffId, "CATALOG_PRODUCT_UPDATE", "CATALOG_PRODUCT", String.valueOf(productId),
            java.util.Map.of("sourceKind", existing.sourceKind()));
        return find(productId);
    }

    private void changed(long productId) {
        search.enqueue(productId);
        cache.invalidateAfterCommit();
    }

    private ProductRow find(long productId) {
        return jdbc.query(PRODUCT_SQL + " where p.id = ?", PRODUCT_MAPPER, productId).stream()
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı."));
    }

    private ProductState state(long productId) {
        return jdbc.query("""
            select id, source_kind, slug, name, description, brand_id, is_active,
                   publication_status, published_at
            from catalog_products
            where id = ?
            for update
            """,
            (rs, rowNum) -> new ProductState(
                rs.getLong("id"),
                rs.getString("source_kind"),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("description"),
                (Long) rs.getObject("brand_id"),
                rs.getBoolean("is_active"),
                rs.getString("publication_status"),
                rs.getObject("published_at", OffsetDateTime.class)
            ),
            productId
        ).stream().findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.")
        );
    }

    private SkuState skuState(long productId) {
        return jdbc.query("""
            select id, sku_code, barcode, public_price, stock_quantity, vat_rate,
                   source_kind, management_version, sale_unit, package_quantity
            from catalog_skus
            where product_id = ?
            order by is_active desc, id
            limit 1
            for update
            """,
            (rs, rowNum) -> new SkuState(
                rs.getLong("id"),
                rs.getString("sku_code"),
                rs.getString("barcode"),
                rs.getBigDecimal("public_price"),
                rs.getBigDecimal("stock_quantity"),
                rs.getBigDecimal("vat_rate"),
                rs.getString("source_kind"),
                rs.getLong("management_version"),
                rs.getString("sale_unit"),
                rs.getBigDecimal("package_quantity")
            ),
            productId
        ).stream().findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.CONFLICT, "Ürünün SKU kaydı yok.")
        );
    }

    ProductInput validate(ProductInput input, boolean create) {
        if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ürün zorunludur.");
        String name = required(input.name(), 320, "name");
        String slug = validSlug(input.slug());
        String brand = required(input.brandName(), 255, "brandName");
        String category = required(input.categorySlug(), 180, "categorySlug");
        String sku = validSku(input.skuCode());
        BigDecimal price = money(input.publicPrice(), "publicPrice");
        BigDecimal stock = stock(input.stockQuantity());
        BigDecimal vat = vat(input.vatRate() == null ? new BigDecimal("20.00") : input.vatRate());
        return new ProductInput(
            name, slug, input.description(), brand, category, sku, validBarcode(input.barcode()),
            price, stock, vat, input.published()
        );
    }

    private long categoryId(String slug) {
        List<Long> rows = jdbc.query(
            "select id from catalog_categories where slug = ? and is_active = true",
            (rs, rowNum) -> rs.getLong(1),
            slug
        );
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kategori bulunamadı.");
        return rows.getFirst();
    }

    private Long upsertBrand(String rawName) {
        String name = required(rawName, 255, "brandName");
        String slug = slugify(name);
        return jdbc.queryForObject("""
            insert into catalog_brands(slug, name, is_active, updated_at)
            values (?, ?, true, now())
            on conflict (name)
            do update set is_active = true, updated_at = now()
            returning id
            """,
            Long.class, slug, name
        );
    }

    private static String slugify(String value) {
        String normalized = value.trim().toLowerCase(new Locale("tr", "TR"))
            .replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i')
            .replace('ö', 'o').replace('ş', 's').replace('ü', 'u')
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        if (normalized.isBlank()) normalized = "marka-" + UUID.randomUUID().toString().substring(0, 8);
        return normalized;
    }

    private static String validSlug(String value) {
        String normalized = required(value, 220, "slug").toLowerCase(Locale.ROOT);
        if (!SLUG.matcher(normalized).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Slug yalnız küçük harf, rakam ve tire içerebilir.");
        }
        return normalized;
    }

    static String validSku(String value) {
        String normalized = required(value, 96, "skuCode");
        if (!SKU.matcher(normalized).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz SKU kodu.");
        }
        return normalized;
    }

    static String validBarcode(String value) {
        if (value == null || value.isEmpty()) return null;
        // Internal barcodes are supported as well as GTINs. Never parse as a number.
        if (value.chars().anyMatch(c -> c < 32 || c > 126)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Barkod yalnız görünür ASCII karakterleri içerebilir.");
        }
        String normalized = value.trim();
        if (normalized.length() > 96) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Barkod en fazla 96 karakter olabilir.");
        return normalized.isEmpty() ? null : normalized;
    }

    private static String publicationStatus(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!List.of("DRAFT", "PUBLISHED", "ARCHIVED").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz yayın durumu.");
        }
        return normalized;
    }

    private static BigDecimal money(BigDecimal value, String field) {
        if (value == null || value.signum() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " sıfır veya pozitif olmalı.");
        }
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal stock(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "stockQuantity sıfır veya pozitif olmalı.");
        }
        return value.setScale(Math.min(3, Math.max(0, value.scale())), java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal vat(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.compareTo(new BigDecimal("100")) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "vatRate 0-100 arasında olmalı.");
        }
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static String required(String value, int max, String field) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz " + field + ".");
        }
        return value.trim();
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record ProductInput(
        String name,
        String slug,
        String description,
        String brandName,
        String categorySlug,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        BigDecimal stockQuantity,
        BigDecimal vatRate,
        boolean published
    ) {}

    public record ProductPatch(
        String name,
        String slug,
        String description,
        String brandName,
        String categorySlug,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        BigDecimal stockQuantity,
        BigDecimal vatRate,
        String publicationStatus,
        Boolean active,
        /** Management version of the SKU being edited; see {@link ProductRow#primarySkuVersion()}. */
        Long skuVersion
    ) {
        public ProductPatch(String name, String slug, String description, String brandName, String categorySlug,
                            String skuCode, String barcode, BigDecimal publicPrice, BigDecimal stockQuantity,
                            BigDecimal vatRate, String publicationStatus, Boolean active) {
            this(name, slug, description, brandName, categorySlug, skuCode, barcode, publicPrice,
                stockQuantity, vatRate, publicationStatus, active, null);
        }
    }

    public record ProductRow(
        long id,
        String sourceKind,
        String erpProductId,
        String slug,
        String name,
        String description,
        boolean active,
        String publicationStatus,
        OffsetDateTime publishedAt,
        String brandName,
        String categorySlug,
        String categoryName,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        BigDecimal stockQuantity,
        BigDecimal vatRate,
        int imageCount,
        int videoCount,
        OffsetDateTime updatedAt,
        int skuCount,
        List<String> qualityIssues,
        /** The SKU the legacy product form edits (first active, then lowest id) and its optimistic version. */
        Long primarySkuId,
        Long primarySkuVersion,
        String saleUnit,
        BigDecimal packageQuantity
    ) {}

    public record ProductPage(List<ProductRow> items, long total, int page, int size) {}
    public record ProductCode(long id, String skuCode, String barcode, boolean active, BigDecimal stockQuantity) {}

    public record CategoryRow(long id, String slug, String name) {}
    public record BrandRow(long id, String slug, String name) {}

    private record ProductState(
        long id,
        String sourceKind,
        String slug,
        String name,
        String description,
        Long brandId,
        boolean active,
        String publicationStatus,
        OffsetDateTime publishedAt
    ) {}

    private record SkuState(
        long id,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        BigDecimal stockQuantity,
        BigDecimal vatRate,
        String sourceKind,
        long version,
        String saleUnit,
        BigDecimal packageQuantity
    ) {}
}
