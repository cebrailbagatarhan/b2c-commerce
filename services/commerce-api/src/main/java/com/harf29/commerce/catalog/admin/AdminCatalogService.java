package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.cache.CatalogCacheInvalidationCoordinator;
import com.harf29.commerce.search.SearchIndexOutboxRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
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

    public AdminCatalogService(
        JdbcTemplate jdbc,
        CatalogCacheInvalidationCoordinator cache,
        SearchIndexOutboxRepository search,
        StaffAuditRepository audit
    ) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.search = search;
        this.audit = audit;
    }

    public List<ProductRow> products(int limit) {
        int safe = Math.max(1, Math.min(limit, 500));
        return jdbc.query("""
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
                   coalesce(media.images, 0) as image_count,
                   coalesce(media.videos, 0) as video_count,
                   p.updated_at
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
                select s.sku_code, s.barcode, s.public_price, s.stock_quantity, s.vat_rate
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
            order by p.updated_at desc, p.id desc
            limit ?
            """,
            (rs, rowNum) -> new ProductRow(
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
                rs.getObject("updated_at", OffsetDateTime.class)
            ),
            safe
        );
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
        ProductInput value = validate(input, true);
        long categoryId = categoryId(value.categorySlug());
        Long brandId = upsertBrand(value.brandName());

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
                source_revision, external_version, synced_at, updated_at
            )
            values (?, ?, ?, 'default', ?, 'AD', 'TRY', ?, ?, ?, true, 0, 'admin-v1', now(), now())
            """,
            productId,
            "ADMIN-SKU-" + UUID.randomUUID(),
            value.skuCode(),
            emptyToNull(value.barcode()),
            value.vatRate(),
            value.publicPrice(),
            value.stockQuantity()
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
                    "Netsis kaynaklı ürünün SKU/fiyat/stok alanı admin tarafından değiştirilemez."
                );
            }
            SkuState sku = skuState(productId);
            String skuCode = patch.skuCode() == null ? sku.skuCode() : validSku(patch.skuCode());
            String barcode = patch.barcode() == null ? sku.barcode() : emptyToNull(patch.barcode());
            BigDecimal price = patch.publicPrice() == null ? sku.publicPrice() : money(patch.publicPrice(), "publicPrice");
            BigDecimal stock = patch.stockQuantity() == null ? sku.stockQuantity() : stock(patch.stockQuantity());
            BigDecimal vat = patch.vatRate() == null ? sku.vatRate() : vat(patch.vatRate());
            jdbc.update("""
                update catalog_skus
                set sku_code = ?, barcode = ?, public_price = ?, stock_quantity = ?,
                    vat_rate = ?, updated_at = now()
                where id = ?
                """, skuCode, barcode, price, stock, vat, sku.id());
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
        return products(500).stream()
            .filter(product -> product.id() == productId)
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
            select id, sku_code, barcode, public_price, stock_quantity, vat_rate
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
                rs.getBigDecimal("vat_rate")
            ),
            productId
        ).stream().findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.CONFLICT, "Ürünün SKU kaydı yok.")
        );
    }

    private ProductInput validate(ProductInput input, boolean create) {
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
            name, slug, input.description(), brand, category, sku, input.barcode(),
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

    private static String validSku(String value) {
        String normalized = required(value, 96, "skuCode");
        if (!SKU.matcher(normalized).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz SKU kodu.");
        }
        return normalized;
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
        Boolean active
    ) {}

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
        OffsetDateTime updatedAt
    ) {}

    public record CategoryRow(long id, String slug, String name) {}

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
        BigDecimal vatRate
    ) {}
}
