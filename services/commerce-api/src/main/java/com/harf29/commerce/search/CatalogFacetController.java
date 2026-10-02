package com.harf29.commerce.search;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
public class CatalogFacetController {
    private final JdbcTemplate jdbc;
    public CatalogFacetController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Choice(String value,String label) {}
    public record Facets(List<Choice> brands,List<Choice> attributes) {}
    @GetMapping("/api/v1/search/facets")
    @Transactional(readOnly=true)
    public Facets facets(@RequestParam(defaultValue="") String category) {
        if(category.length()>180)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String scope="""
            from catalog_products p
            where p.is_active and p.publication_status='PUBLISHED' and p.published_at<=now()
            and exists(select 1 from catalog_skus s where s.product_id=p.id and s.is_active and s.public_price is not null)
            and (?='' or exists(select 1 from catalog_product_categories pc join catalog_categories c on c.id=pc.category_id
                where pc.product_id=p.id and c.is_active and c.slug=?))
            """;
        String cte="with visible as (select p.id,p.brand_id "+scope+") ";
        var brands=jdbc.query(cte+"select distinct b.slug,b.name from visible p join catalog_brands b on b.id=p.brand_id order by b.name,b.slug",
            (rs,n)->new Choice(rs.getString(1),rs.getString(2)),category,category);
        var attributes=jdbc.query(cte+"""
            select distinct a.code||':'||o.code value,a.name||': '||o.label label
            from visible p join catalog_skus s on s.product_id=p.id and s.is_active and s.public_price is not null
            join catalog_sku_option_values v on v.sku_id=s.id
            join catalog_attributes a on a.id=v.attribute_id
            join catalog_attribute_options o on o.id=v.option_id
            where length(a.code)<=64 and length(o.code)<=120
            union
            select distinct a.code||':'||v.value_text,a.name||': '||v.value_text
            from visible p join catalog_product_attribute_values v on v.product_id=p.id
            join catalog_attributes a on a.id=v.attribute_id
            where length(a.code)<=64 and length(v.value_text) between 1 and 120
            order by label,value
            """,(rs,n)->new Choice(rs.getString(1),rs.getString(2)),category,category);
        return new Facets(brands,attributes);
    }
}
