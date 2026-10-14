package com.harf29.commerce.catalog.links;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import com.harf29.commerce.catalog.PublicCatalogRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Admin-curated "Bununla birlikte kullanılır" links (type COMPLEMENTARY). The list is replaced as a whole so
 * add, remove and reorder are one atomic, audited operation. Nothing is inferred from customer behaviour.
 */
@Service
public class ProductLinkService {
    public static final int MAX_LINKS = 12;
    static final String TYPE = "COMPLEMENTARY";

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final PublicCatalogRepository catalog;

    public ProductLinkService(JdbcTemplate jdbc, StaffAuditRepository audit, PublicCatalogRepository catalog) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public List<AdminLink> list(long productId) {
        requireProduct(productId, false);
        return adminLinks(productId);
    }

    @Transactional
    public List<AdminLink> replace(long staffId, long productId, List<Long> requested) {
        requireProduct(productId, true);
        List<Long> ids = requested == null ? List.of() : requested;
        if (ids.size() > MAX_LINKS) {
            throw bad("En fazla " + MAX_LINKS + " tamamlayıcı ürün ekleyebilirsin.");
        }
        Set<Long> seen = new HashSet<>();
        for (Long id : ids) {
            if (id == null) throw bad("Geçersiz ürün.");
            if (id == productId) throw bad("Ürün kendisiyle ilişkilendirilemez.");
            if (!seen.add(id)) throw bad("Aynı ürün listede birden fazla kez yer alamaz.");
        }
        if (!ids.isEmpty()) {
            Integer found = jdbc.queryForObject(
                "select count(*) from catalog_products where id = any(?)",
                Integer.class, (Object) ids.toArray(new Long[0]));
            if (found == null || found != ids.size()) throw bad("Listedeki ürünlerden biri bulunamadı.");
        }

        List<Long> before = jdbc.queryForList("""
            select linked_product_id from catalog_product_links
            where product_id = ? and link_type = ? order by position
            """, Long.class, productId, TYPE);
        if (before.equals(ids)) return adminLinks(productId);

        jdbc.update("delete from catalog_product_links where product_id = ? and link_type = ?", productId, TYPE);
        for (int i = 0; i < ids.size(); i++) {
            jdbc.update("""
                insert into catalog_product_links(product_id, linked_product_id, link_type, position, created_by)
                values (?, ?, ?, ?, ?)
                """, productId, ids.get(i), TYPE, i + 1, staffId);
        }
        audit.record(staffId, "CATALOG_PRODUCT_LINKS_UPDATE", "CATALOG_PRODUCT", String.valueOf(productId),
            Map.of("linkType", TYPE, "before", before, "after", ids));
        return adminLinks(productId);
    }

    /** Public rail: linked products that are published, visible and priced right now, in curated order. */
    @Transactional(readOnly = true)
    public List<PublicCatalogProductSummary> publicRail(String slug) {
        List<String> slugs = jdbc.queryForList("""
            select l.slug
            from catalog_products p
            join catalog_product_links k on k.product_id = p.id and k.link_type = ?
            join catalog_products l on l.id = k.linked_product_id
            where p.slug = ?
              and p.is_active and p.publication_status = 'PUBLISHED' and p.published_at <= now()
              and l.is_active and l.publication_status = 'PUBLISHED' and l.published_at <= now()
            order by k.position
            """, String.class, TYPE, slug);
        return catalog.productsBySlugs(slugs);
    }

    private List<AdminLink> adminLinks(long productId) {
        return jdbc.query("""
            select l.id, l.slug, l.name, l.publication_status, l.is_active, k.position,
                   (l.is_active and l.publication_status = 'PUBLISHED' and l.published_at <= now()) as visible
            from catalog_product_links k
            join catalog_products l on l.id = k.linked_product_id
            where k.product_id = ? and k.link_type = ?
            order by k.position
            """, (rs, n) -> new AdminLink(
                rs.getLong("id"), rs.getString("slug"), rs.getString("name"),
                rs.getString("publication_status"), rs.getBoolean("is_active"),
                rs.getInt("position"), rs.getBoolean("visible")),
            productId, TYPE);
    }

    private void requireProduct(long productId, boolean lock) {
        List<Long> rows = jdbc.queryForList(
            "select id from catalog_products where id = ?" + (lock ? " for update" : ""), Long.class, productId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record AdminLink(
        long productId, String slug, String name, String publicationStatus,
        boolean active, int position, boolean visibleOnStore
    ) {}
}
