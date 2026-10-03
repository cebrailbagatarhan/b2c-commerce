package com.harf29.commerce.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SqlCatalogSearchRepository {
    private final JdbcTemplate jdbc;

    public SqlCatalogSearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public CatalogSearchEngineResult search(CatalogSearchQuery query) {
        SqlParts parts = buildWhere(query);
        String orderBy = orderBy(query);

        Long total = jdbc.queryForObject(
            "select count(*) from catalog_products p left join catalog_brands b on b.id = p.brand_id "
                + parts.where(),
            Long.class,
            parts.args().toArray()
        );

        List<Object> pageArgs = new ArrayList<>(parts.args());
        if (query.sort() == CatalogSearchSort.RELEVANCE && !query.query().isBlank()) {
            pageArgs.add(query.query());
            pageArgs.add(query.query());
            pageArgs.add(query.query());
        }
        pageArgs.add(query.size());
        pageArgs.add(query.page() * query.size());

        List<Long> ids = jdbc.query(
            "select p.id from catalog_products p left join catalog_brands b on b.id = p.brand_id "
                + parts.where()
                + orderBy
                + " limit ? offset ?",
            (rs, rowNum) -> rs.getLong("id"),
            pageArgs.toArray()
        );

        return new CatalogSearchEngineResult(
            ids,
            total == null ? 0 : total,
            suggestions(query.query())
        );
    }

    public List<String> suggest(String query, int limit) {
        return suggestions(query).stream().limit(limit).toList();
    }

    private List<String> suggestions(String query) {
        if (query == null || query.isBlank()) return List.of();
        String normalized = "%" + literal(query.trim()) + "%";
        List<String> rows = jdbc.query("""
            select p.name
            from catalog_products p
            where p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
              and exists (
                select 1 from catalog_skus s
                where s.product_id = p.id and s.is_active = true and s.public_price is not null
              )
              and (translate(lower(p.name), 'çğıöşü', 'cgiosu')
                  like translate(lower(?), 'çğıöşü', 'cgiosu') escape '!'
                  or (length(?)>=3 and public.word_similarity(translate(lower(?), 'çğıöşü', 'cgiosu'), translate(lower(p.name), 'çğıöşü', 'cgiosu'))>=0.5))
            order by p.published_at desc, p.id
            limit 10
            """,
            (rs, rowNum) -> rs.getString("name"),
            normalized, query.trim(), query.trim()
        );
        return new ArrayList<>(new LinkedHashSet<>(rows));
    }

    private SqlParts buildWhere(CatalogSearchQuery query) {
        StringBuilder where = new StringBuilder("""
            where p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
              and exists (
                select 1 from catalog_skus public_sku
                where public_sku.product_id = p.id
                  and public_sku.is_active = true
                  and public_sku.public_price is not null
              )
            """);
        List<Object> args = new ArrayList<>();

        if (!query.query().isBlank()) {
            where.append("""
              and (
                translate(lower(coalesce(p.name, '')), 'çğıöşü', 'cgiosu')
                    like '%' || translate(lower(?), 'çğıöşü', 'cgiosu') || '%' escape '!'
                or translate(lower(coalesce(p.description, '')), 'çğıöşü', 'cgiosu')
                    like '%' || translate(lower(?), 'çğıöşü', 'cgiosu') || '%' escape '!'
                or translate(lower(coalesce(b.name, '')), 'çğıöşü', 'cgiosu')
                    like '%' || translate(lower(?), 'çğıöşü', 'cgiosu') || '%' escape '!'
                or (length(?)>=3 and public.word_similarity(translate(lower(?), 'çğıöşü', 'cgiosu'), translate(lower(p.name), 'çğıöşü', 'cgiosu'))>=0.5)
                or exists (
                    select 1 from catalog_skus exact_sku
                    where exact_sku.product_id = p.id
                      and exact_sku.is_active = true
                      and (
                        lower(exact_sku.sku_code) = lower(?)
                        or exact_sku.barcode = ?
                      )
                )
              )
            """);
            for (int index = 0; index < 3; index++) args.add(literal(query.query()));
            for (int index = 0; index < 4; index++) args.add(query.query());
        }

        if (!query.categories().isEmpty()) {
            where.append("""
              and exists (
                select 1
                from catalog_product_categories pc
                join catalog_categories c on c.id = pc.category_id
                where pc.product_id = p.id and c.is_active = true and c.slug in (
            """);
            appendPlaceholders(where, query.categories().size());
            where.append("))");
            args.addAll(query.categories());
        }

        if (!query.brands().isEmpty()) {
            where.append(" and b.slug in (");
            appendPlaceholders(where, query.brands().size());
            where.append(")");
            args.addAll(query.brands());
        }

        if (query.minPrice() != null || query.maxPrice() != null) {
            where.append("""
              and exists (
                select 1 from catalog_skus price_sku
                where price_sku.product_id = p.id
                  and price_sku.is_active = true
                  and price_sku.public_price is not null
            """);
            if (query.minPrice() != null) {
                where.append(" and price_sku.public_price >= ?");
                args.add(query.minPrice());
            }
            if (query.maxPrice() != null) {
                where.append(" and price_sku.public_price <= ?");
                args.add(query.maxPrice());
            }
            where.append(")");
        }

        query.attributes().forEach((code, values) -> {
            if (values.isEmpty()) return;
            where.append("""
              and (
                exists (
                  select 1
                  from catalog_product_attribute_values pav
                  join catalog_attributes a on a.id = pav.attribute_id
                  where pav.product_id = p.id
                    and a.code = ?
                    and pav.value_text in (
            """);
            args.add(code);
            appendPlaceholders(where, values.size());
            where.append("""
                    )
                )
                or exists (
                  select 1
                  from catalog_skus avs
                  join catalog_sku_option_values sov on sov.sku_id = avs.id
                  join catalog_attributes a on a.id = sov.attribute_id
                  join catalog_attribute_options o on o.id = sov.option_id
                  where avs.product_id = p.id
                    and avs.is_active = true
                    and a.code = ?
                    and (o.code in (
            """);
            args.addAll(values);
            args.add(code);
            appendPlaceholders(where, values.size());
            where.append(") or o.label in (");
            args.addAll(values);
            appendPlaceholders(where, values.size());
            where.append("))) )");
            args.addAll(values);
        });

        return new SqlParts(where.toString(), args);
    }

    private String orderBy(CatalogSearchQuery query) {
        return switch (query.sort()) {
            case PRICE_ASC -> """
                order by (
                  select min(s.public_price) from catalog_skus s
                  where s.product_id = p.id and s.is_active = true and s.public_price is not null
                ) asc, p.id asc
                """;
            case PRICE_DESC -> """
                order by (
                  select min(s.public_price) from catalog_skus s
                  where s.product_id = p.id and s.is_active = true and s.public_price is not null
                ) desc, p.id asc
                """;
            case NEWEST -> " order by p.published_at desc, p.id asc ";
            case RELEVANCE -> query.query().isBlank()
                ? " order by p.published_at desc, p.id asc "
                : """
                  order by
                    case when exists (
                      select 1 from catalog_skus s
                      where s.product_id = p.id
                        and s.is_active = true
                        and (lower(s.sku_code) = lower(?) or s.barcode = ?)
                    ) then 0 else 1 end,
                    public.word_similarity(translate(lower(?), 'çğıöşü', 'cgiosu'), translate(lower(p.name), 'çğıöşü', 'cgiosu')) desc,
                    p.published_at desc,
                    p.id asc
                  """;
        };
    }

    private void appendPlaceholders(StringBuilder sql, int count) {
        for (int index = 0; index < count; index++) {
            if (index > 0) sql.append(",");
            sql.append("?");
        }
    }

    private static String literal(String value) { return value.replace("!","!!").replace("%","!%").replace("_","!_"); }

    private record SqlParts(String where, List<Object> args) {}
}
