package com.harf29.commerce.salesfeed;

import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads the PUBLIC storefront catalog projection only (published + active products, active SKUs). Same
 * visibility predicate as {@code PublicCatalogRepository}; cost, B2B and ERP columns are never selected.
 */
@Repository
public class FeedRepository {
    private final JdbcTemplate jdbc;

    public FeedRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<FeedRow> rows() {
        Map<Long, String> categoryPaths = categoryPaths();
        return jdbc.query("""
            select p.slug, p.name, p.description, b.name as brand,
                   s.sku_code, s.barcode, s.public_price, s.currency, s.stock_quantity, s.sale_unit,
                   (select pc.category_id from catalog_product_categories pc
                      join catalog_categories c on c.id = pc.category_id and c.is_active = true
                     where pc.product_id = p.id and pc.is_primary = true
                     order by pc.sort_order, pc.category_id limit 1) as category_id,
                   (select array_agg(a.code order by a.sort_order, a.id, o.sort_order, o.id)
                      from catalog_sku_option_values v
                      join catalog_attributes a on a.id = v.attribute_id
                      join catalog_attribute_options o on o.id = v.option_id
                     where v.sku_id = s.id) as option_codes,
                   (select array_agg(o.label order by a.sort_order, a.id, o.sort_order, o.id)
                      from catalog_sku_option_values v
                      join catalog_attributes a on a.id = v.attribute_id
                      join catalog_attribute_options o on o.id = v.option_id
                     where v.sku_id = s.id) as option_labels,
                   (select array_agg(i.cdn_url order by i.sort_order, i.id)
                      from catalog_product_images i where i.sku_id = s.id) as sku_images,
                   (select array_agg(i.cdn_url order by i.sort_order, i.id)
                      from catalog_product_images i where i.product_id = p.id) as product_images
            from catalog_products p
            join catalog_skus s on s.product_id = p.id and s.is_active = true
            left join catalog_brands b on b.id = p.brand_id
            where p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            order by p.slug, s.id
            """,
            (rs, rowNum) -> {
                Long categoryId = (Long) rs.getObject("category_id");
                return new FeedRow(
                    rs.getString("slug"),
                    rs.getString("name"),
                    rs.getString("description"),
                    rs.getString("brand"),
                    rs.getString("sku_code"),
                    rs.getString("barcode"),
                    rs.getBigDecimal("public_price"),
                    rs.getString("currency"),
                    rs.getBigDecimal("stock_quantity"),
                    rs.getString("sale_unit"),
                    strings(rs.getArray("option_codes")),
                    strings(rs.getArray("option_labels")),
                    strings(rs.getArray("sku_images")),
                    strings(rs.getArray("product_images")),
                    categoryId == null ? null : categoryPaths.get(categoryId));
            });
    }

    private Map<Long, String> categoryPaths() {
        record Cat(String name, Long parentId) {}
        Map<Long, Cat> all = new HashMap<>();
        jdbc.query("select id, name, parent_id from catalog_categories where is_active = true", rs -> {
            long parent = rs.getLong("parent_id");
            all.put(rs.getLong("id"), new Cat(rs.getString("name"), rs.wasNull() ? null : parent));
        });
        Map<Long, String> paths = new HashMap<>();
        for (Long id : all.keySet()) {
            List<String> names = new ArrayList<>();
            Long current = id;
            int guard = 0;
            while (current != null && all.containsKey(current) && guard++ < 10) {
                names.add(all.get(current).name());
                current = all.get(current).parentId();
            }
            Collections.reverse(names);
            paths.put(id, String.join(" > ", names));
        }
        return paths;
    }

    private static List<String> strings(Array array) throws SQLException {
        if (array == null) return List.of();
        Object[] values = (Object[]) array.getArray();
        List<String> list = new ArrayList<>(values.length);
        for (Object value : values) list.add(value == null ? null : value.toString());
        return list;
    }
}
