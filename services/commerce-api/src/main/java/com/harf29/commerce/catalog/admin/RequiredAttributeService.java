package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Required category attributes (V41). A category can require attributes from {@code catalog_attributes};
 * a product must have a value for each requirement of its own categories <em>and their ancestors</em>
 * (either a product attribute value or a variant option on one of its SKUs). Products that do not are
 * found by the data-quality filter {@code MISSING_REQUIRED_ATTRIBUTE}.
 *
 * <p>This is a content-quality rule only: it never blocks saving, publishing or ERP sync.
 */
@Service
public class RequiredAttributeService {
    static final int MAX_PER_CATEGORY = 30;

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;

    public RequiredAttributeService(JdbcTemplate jdbc, StaffAuditRepository audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public List<AttributeRow> attributes() {
        return jdbc.query("select id, code, name, data_type from catalog_attributes order by sort_order, name, id",
            (rs, row) -> new AttributeRow(rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("data_type")));
    }

    /** Every category that currently requires something, with its attributes. */
    public List<CategoryRequirement> requirements() {
        record Flat(long categoryId, String slug, String categoryName, AttributeRow attribute) {}
        List<Flat> rows = jdbc.query("""
            select c.id as category_id, c.slug, c.name as category_name, a.id as attribute_id, a.code, a.name, a.data_type
            from catalog_category_required_attributes ra
            join catalog_categories c on c.id = ra.category_id
            join catalog_attributes a on a.id = ra.attribute_id
            order by c.name, c.id, a.sort_order, a.name, a.id
            """, (rs, row) -> new Flat(rs.getLong("category_id"), rs.getString("slug"), rs.getString("category_name"),
            new AttributeRow(rs.getLong("attribute_id"), rs.getString("code"), rs.getString("name"), rs.getString("data_type"))));
        Map<Long, CategoryRequirement> byCategory = new LinkedHashMap<>();
        for (Flat row : rows) {
            byCategory.computeIfAbsent(row.categoryId(),
                id -> new CategoryRequirement(id, row.slug(), row.categoryName(), new ArrayList<>()))
                .attributes().add(row.attribute());
        }
        return List.copyOf(byCategory.values());
    }

    /** Replaces the requirement set of one category. An empty list removes all requirements. */
    @Transactional
    public CategoryRequirement replace(long staffId, long categoryId, List<Long> attributeIds) {
        Set<Long> wanted = new LinkedHashSet<>(attributeIds == null ? List.of() : attributeIds);
        if (wanted.size() > MAX_PER_CATEGORY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Bir kategori en fazla " + MAX_PER_CATEGORY + " zorunlu özellik alabilir.");
        }
        List<Map<String, Object>> category = jdbc.queryForList(
            "select id, slug, name from catalog_categories where id = ? for update", categoryId);
        if (category.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Kategori bulunamadı.");
        if (!wanted.isEmpty()) {
            Integer known = jdbc.queryForObject("select count(*) from catalog_attributes where id = any (?)",
                Integer.class, (Object) wanted.toArray(Long[]::new));
            if (known == null || known != wanted.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bilinmeyen özellik seçildi.");
            }
        }
        Set<Long> current = new LinkedHashSet<>(jdbc.queryForList(
            "select attribute_id from catalog_category_required_attributes where category_id = ?", Long.class, categoryId));
        Set<Long> added = new LinkedHashSet<>(wanted);
        added.removeAll(current);
        Set<Long> removed = new LinkedHashSet<>(current);
        removed.removeAll(wanted);
        for (Long id : removed) {
            jdbc.update("delete from catalog_category_required_attributes where category_id = ? and attribute_id = ?", categoryId, id);
        }
        for (Long id : added) {
            jdbc.update("insert into catalog_category_required_attributes(category_id, attribute_id, created_by) values (?, ?, ?)",
                categoryId, id, staffId);
        }
        if (!added.isEmpty() || !removed.isEmpty()) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("categorySlug", category.getFirst().get("slug"));
            metadata.put("added", List.copyOf(added));
            metadata.put("removed", List.copyOf(removed));
            audit.record(staffId, "CATALOG_REQUIRED_ATTRIBUTES_UPDATE", "CATALOG_CATEGORY", String.valueOf(categoryId), metadata);
        }
        return requirements().stream().filter(row -> row.categoryId() == categoryId).findFirst()
            .orElse(new CategoryRequirement(categoryId, (String) category.getFirst().get("slug"),
                (String) category.getFirst().get("name"), List.of()));
    }

    /** The required attributes one product is missing (same rule as the list filter), with the requiring category. */
    public List<MissingAttribute> missingFor(long productId) {
        Integer exists = jdbc.queryForObject("select count(*) from catalog_products where id = ?", Integer.class, productId);
        if (exists == null || exists == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
        return jdbc.query("""
            with recursive cats(id, parent_id, origin_id) as (
                select c.id, c.parent_id, c.id from catalog_product_categories pc
                join catalog_categories c on c.id = pc.category_id where pc.product_id = ?
                union
                select c.id, c.parent_id, cats.origin_id from catalog_categories c join cats on c.id = cats.parent_id
            )
            select a.id, a.code, a.name, min(req.name) as category_name, a.sort_order
            from cats
            join catalog_category_required_attributes ra on ra.category_id = cats.id
            join catalog_attributes a on a.id = ra.attribute_id
            join catalog_categories req on req.id = cats.id
            where not exists (select 1 from catalog_product_attribute_values v
                              where v.product_id = ? and v.attribute_id = ra.attribute_id
                                and nullif(trim(v.value_text), '') is not null)
              and not exists (select 1 from catalog_sku_option_values sov
                              join catalog_skus s on s.id = sov.sku_id
                              where s.product_id = ? and sov.attribute_id = ra.attribute_id)
            group by a.id, a.code, a.name, a.sort_order
            order by a.sort_order, a.name, a.id
            """, (rs, row) -> new MissingAttribute(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
            rs.getString("category_name")), productId, productId, productId);
    }

    public record AttributeRow(long id, String code, String name, String dataType) {}
    public record CategoryRequirement(long categoryId, String categorySlug, String categoryName, List<AttributeRow> attributes) {}
    public record MissingAttribute(long id, String code, String name, String requiredByCategory) {}
}
