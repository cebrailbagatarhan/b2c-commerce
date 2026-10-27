package com.harf29.commerce.catalog.admin;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only data source for barcode label printing (K2). It returns what is printed on a label:
 * product name, SKU code, barcode and the current public price straight from {@code catalog_skus}
 * (KDV dahil retail price, the same value the storefront shows). Nothing is written, no customer data
 * is involved, and codes are always strings so leading zeros survive.
 *
 * <p>{@code symbology} is only a hint derived from the barcode shape (13 digits = EAN13, 8 digits = EAN8,
 * anything else = CODE128). It does NOT claim the code is a valid GTIN; the check digit is verified by the
 * client before printing and a wrong EAN is refused rather than corrected.
 *
 * <p>{@code variantLabel} is the SKU's own option combination ("Renk: Mavi, Beden: M"; null for a single-variant
 * product) and {@code saleUnit}/{@code packageQuantity} are the managed sale unit ("KUTU" + 12 = 12'li kutu), so two
 * variants or a single item and its box never print the same label text. {@code productIds} expands to every SKU of
 * the product for one-click variant label sheets.
 */
@RestController
@RequestMapping("/api/v1/admin/labels")
public class LabelDataController {
    static final int MAX_IDS = 200;
    static final int SEARCH_LIMIT = 25;

    public record LabelItem(
        long skuId, long productId, String productName, String skuCode, String barcode,
        String symbology, BigDecimal publicPrice, String currency, boolean active, boolean published,
        String variantLabel, String saleUnit, BigDecimal packageQuantity
    ) {}

    public record LabelData(List<LabelItem> items, List<String> unknown) {}

    private static final String SELECT = """
        select s.id, s.product_id, p.name, s.sku_code, s.barcode, s.public_price, s.currency, s.is_active,
               (p.publication_status = 'PUBLISHED' and p.is_active) as published,
               s.sale_unit, s.package_quantity,
               (select string_agg(a.name || ': ' || o.label, ', ' order by a.sort_order, a.id)
                  from catalog_sku_option_values v
                  join catalog_attributes a on a.id = v.attribute_id
                  join catalog_attribute_options o on o.id = v.option_id
                 where v.sku_id = s.id) as variant_label
        from catalog_skus s join catalog_products p on p.id = s.product_id
        """;

    private final JdbcTemplate jdbc;

    public LabelDataController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** SKU-level search by product name, SKU code or barcode (first 25 matches). */
    @GetMapping("/skus")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT','WAREHOUSE')")
    @Transactional(readOnly = true)
    public List<LabelItem> search(@RequestParam(defaultValue = "") String q) {
        String term = q == null ? "" : q.trim();
        if (term.length() < 2) return List.of();
        if (term.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arama en fazla 200 karakter olabilir.");
        String like = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return jdbc.query(SELECT + """
            where p.name ilike ? escape '!' or s.sku_code ilike ? escape '!' or s.barcode ilike ? escape '!'
            order by (s.sku_code = ? or s.barcode = ?) desc, p.name, s.id
            limit ?
            """, (rs, n) -> map(rs), like, like, like, term, term, SEARCH_LIMIT);
    }

    /** Label data for explicit SKU ids and/or SKU codes. Unknown references are listed, never guessed. */
    @GetMapping("/data")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT','WAREHOUSE')")
    @Transactional(readOnly = true)
    public LabelData data(
        @RequestParam(defaultValue = "") List<String> ids,
        @RequestParam(defaultValue = "") List<String> codes,
        @RequestParam(defaultValue = "") List<String> productIds
    ) {
        List<String> idRefs = split(ids);
        List<String> codeRefs = split(codes);
        List<String> productRefs = split(productIds);
        if (idRefs.size() + codeRefs.size() + productRefs.size() > MAX_IDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "En fazla " + MAX_IDS + " SKU istenebilir.");
        }
        Map<Long, LabelItem> found = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (String ref : idRefs) {
            long id;
            try {
                id = Long.parseLong(ref);
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz SKU kimliği.");
            }
            if (!seen.add(id)) continue;
            List<LabelItem> rows = jdbc.query(SELECT + " where s.id = ?", (rs, n) -> map(rs), id);
            if (rows.isEmpty()) unknown.add(ref); else found.put(id, rows.get(0));
        }
        for (String code : codeRefs) {
            List<LabelItem> rows = jdbc.query(SELECT + " where s.sku_code = ?", (rs, n) -> map(rs), code);
            if (rows.isEmpty()) unknown.add(code);
            else if (seen.add(rows.get(0).skuId())) found.put(rows.get(0).skuId(), rows.get(0));
        }
        for (String ref : productRefs) {
            long productId;
            try {
                productId = Long.parseLong(ref);
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz ürün kimliği.");
            }
            // Every variant of the product (active or not; the client flags passive ones). One extra row proves overflow.
            List<LabelItem> rows = jdbc.query(SELECT + " where s.product_id = ? order by s.id limit ?",
                (rs, n) -> map(rs), productId, MAX_IDS + 1);
            if (rows.isEmpty()) unknown.add("ürün " + ref);
            for (LabelItem row : rows) if (seen.add(row.skuId())) found.put(row.skuId(), row);
            if (found.size() > MAX_IDS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "En fazla " + MAX_IDS + " SKU istenebilir.");
            }
        }
        return new LabelData(List.copyOf(found.values()), List.copyOf(unknown));
    }

    private static List<String> split(List<String> values) {
        return values.stream().flatMap(v -> Arrays.stream(v.split(","))).map(String::trim).filter(v -> !v.isEmpty()).toList();
    }

    private static LabelItem map(java.sql.ResultSet rs) throws java.sql.SQLException {
        String barcode = rs.getString("barcode");
        return new LabelItem(
            rs.getLong("id"), rs.getLong("product_id"), rs.getString("name"), rs.getString("sku_code"), barcode,
            symbologyHint(barcode), rs.getBigDecimal("public_price"), rs.getString("currency"),
            rs.getBoolean("is_active"), rs.getBoolean("published"),
            rs.getString("variant_label"), rs.getString("sale_unit"), rs.getBigDecimal("package_quantity")
        );
    }

    static String symbologyHint(String barcode) {
        if (barcode == null || barcode.isBlank()) return null;
        boolean digits = barcode.chars().allMatch(c -> c >= '0' && c <= '9');
        if (digits && barcode.length() == 13) return "EAN13";
        if (digits && barcode.length() == 8) return "EAN8";
        return "CODE128";
    }
}
