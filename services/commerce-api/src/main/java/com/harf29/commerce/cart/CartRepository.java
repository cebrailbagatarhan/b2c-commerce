package com.harf29.commerce.cart;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CartRepository {
    private final JdbcTemplate jdbc;

    public CartRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public CartRow getOrCreateCustomer(long accountId) {
        return jdbc.queryForObject("""
            insert into commerce_carts(customer_account_id, status, last_seen_at)
            values (?, 'OPEN', now())
            on conflict (customer_account_id) where status = 'OPEN' and customer_account_id is not null
            do update set last_seen_at = now(), updated_at = now()
            returning id, customer_account_id, guest_token_hash, status, merged_into_cart_id,
                      version, last_seen_at, created_at, updated_at
            """, this::mapCart, accountId);
    }

    public CartRow createGuest(String tokenHash) {
        return jdbc.queryForObject("""
            insert into commerce_carts(guest_token_hash, status, last_seen_at)
            values (?, 'OPEN', now())
            returning id, customer_account_id, guest_token_hash, status, merged_into_cart_id,
                      version, last_seen_at, created_at, updated_at
            """, this::mapCart, tokenHash);
    }

    public Optional<CartRow> findOpenGuest(String tokenHash) {
        if (tokenHash == null || tokenHash.isBlank()) return Optional.empty();
        return jdbc.query("""
            select id, customer_account_id, guest_token_hash, status, merged_into_cart_id,
                   version, last_seen_at, created_at, updated_at
            from commerce_carts
            where guest_token_hash = ? and status = 'OPEN'
            """, this::mapCart, tokenHash).stream().findFirst();
    }

    public Optional<CartRow> lockOpenGuest(String tokenHash) {
        if (tokenHash == null || tokenHash.isBlank()) return Optional.empty();
        return jdbc.query("""
            select id, customer_account_id, guest_token_hash, status, merged_into_cart_id,
                   version, last_seen_at, created_at, updated_at
            from commerce_carts
            where guest_token_hash = ? and status = 'OPEN'
            for update
            """, this::mapCart, tokenHash).stream().findFirst();
    }

    public CartRow lock(long cartId) {
        return jdbc.queryForObject("""
            select id, customer_account_id, guest_token_hash, status, merged_into_cart_id,
                   version, last_seen_at, created_at, updated_at
            from commerce_carts
            where id = ?
            for update
            """, this::mapCart, cartId);
    }

    public int distinctItemCount(long cartId) {
        Integer value = jdbc.queryForObject(
            "select count(*) from commerce_cart_items where cart_id = ?",
            Integer.class,
            cartId
        );
        return value == null ? 0 : value;
    }

    public Optional<ItemRow> findItem(long cartId, long skuId) {
        return jdbc.query("""
            select ci.sku_id, s.sku_code, p.slug as product_slug, p.name as product_name,
                   b.name as brand_name, ci.quantity, ci.observed_unit_price,
                   ci.observed_stock_quantity, s.public_price as current_unit_price,
                   s.stock_quantity as current_stock_quantity, s.currency,
                   s.sale_unit, s.package_quantity,
                   (
                     s.is_active = true
                     and p.is_active = true
                     and p.publication_status = 'PUBLISHED'
                     and p.published_at <= now()
                     and s.public_price is not null
                   ) as sellable,
                   (
                     select image.cdn_url
                     from catalog_product_images image
                     where image.sku_id = s.id
                        or (image.sku_id is null and image.product_id = p.id)
                     order by case when image.sku_id = s.id then 0 else 1 end,
                              image.sort_order, image.id
                     limit 1
                   ) as image_url
            from commerce_cart_items ci
            join catalog_skus s on s.id = ci.sku_id
            join catalog_products p on p.id = s.product_id
            left join catalog_brands b on b.id = p.brand_id
            where ci.cart_id = ? and ci.sku_id = ?
            """, this::mapItem, cartId, skuId).stream().findFirst();
    }

    public List<ItemRow> listItems(long cartId) {
        return jdbc.query("""
            select ci.sku_id, s.sku_code, p.slug as product_slug, p.name as product_name,
                   b.name as brand_name, ci.quantity, ci.observed_unit_price,
                   ci.observed_stock_quantity, s.public_price as current_unit_price,
                   s.stock_quantity as current_stock_quantity, s.currency,
                   s.sale_unit, s.package_quantity,
                   (
                     s.is_active = true
                     and p.is_active = true
                     and p.publication_status = 'PUBLISHED'
                     and p.published_at <= now()
                     and s.public_price is not null
                   ) as sellable,
                   (
                     select image.cdn_url
                     from catalog_product_images image
                     where image.sku_id = s.id
                        or (image.sku_id is null and image.product_id = p.id)
                     order by case when image.sku_id = s.id then 0 else 1 end,
                              image.sort_order, image.id
                     limit 1
                   ) as image_url
            from commerce_cart_items ci
            join catalog_skus s on s.id = ci.sku_id
            join catalog_products p on p.id = s.product_id
            left join catalog_brands b on b.id = p.brand_id
            where ci.cart_id = ?
            order by ci.created_at, ci.sku_id
            """, this::mapItem, cartId);
    }

    public void insertOrSetQuantity(
        long cartId,
        long skuId,
        int quantity,
        BigDecimal observedUnitPrice,
        BigDecimal observedStock
    ) {
        jdbc.update("""
            insert into commerce_cart_items(
                cart_id, sku_id, quantity, observed_unit_price, observed_stock_quantity
            )
            values (?, ?, ?, ?, ?)
            on conflict (cart_id, sku_id) do update
            set quantity = excluded.quantity,
                updated_at = now()
            """, cartId, skuId, quantity, observedUnitPrice, observedStock);
        touch(cartId);
    }

    public void mergeItem(long targetCartId, ItemRow source, int maxLineQuantity) {
        jdbc.update("""
            insert into commerce_cart_items(
                cart_id, sku_id, quantity, observed_unit_price, observed_stock_quantity
            )
            values (?, ?, ?, ?, ?)
            on conflict (cart_id, sku_id) do update
            set quantity = least(?, commerce_cart_items.quantity + excluded.quantity),
                updated_at = now()
            """,
            targetCartId,
            source.skuId(),
            source.quantity(),
            source.observedUnitPrice(),
            source.observedStockQuantity(),
            maxLineQuantity
        );
        touch(targetCartId);
    }

    public void removeItem(long cartId, long skuId) {
        jdbc.update(
            "delete from commerce_cart_items where cart_id = ? and sku_id = ?",
            cartId,
            skuId
        );
        touch(cartId);
    }

    public void clear(long cartId) {
        jdbc.update("delete from commerce_cart_items where cart_id = ?", cartId);
        touch(cartId);
    }

    public void markMerged(long guestCartId, long targetCartId) {
        jdbc.update("delete from commerce_cart_items where cart_id = ?", guestCartId);
        jdbc.update("""
            update commerce_carts
            set status = 'MERGED',
                merged_into_cart_id = ?,
                version = version + 1,
                updated_at = now(),
                last_seen_at = now()
            where id = ? and status = 'OPEN'
            """, targetCartId, guestCartId);
    }

    public void touch(long cartId) {
        jdbc.update("""
            update commerce_carts
            set version = version + 1, updated_at = now(), last_seen_at = now()
            where id = ? and status = 'OPEN'
            """, cartId);
    }

    private CartRow mapCart(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        Long customerId = (Long) rs.getObject("customer_account_id");
        Long mergedInto = (Long) rs.getObject("merged_into_cart_id");
        return new CartRow(
            rs.getLong("id"),
            customerId,
            rs.getString("guest_token_hash"),
            rs.getString("status"),
            mergedInto,
            rs.getLong("version"),
            rs.getObject("last_seen_at", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private ItemRow mapItem(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new ItemRow(
            rs.getLong("sku_id"),
            rs.getString("sku_code"),
            rs.getString("product_slug"),
            rs.getString("product_name"),
            rs.getString("brand_name"),
            rs.getInt("quantity"),
            rs.getBigDecimal("observed_unit_price"),
            rs.getBigDecimal("observed_stock_quantity"),
            rs.getBigDecimal("current_unit_price"),
            rs.getBigDecimal("current_stock_quantity"),
            rs.getString("currency"),
            rs.getBoolean("sellable"),
            rs.getString("image_url"),
            rs.getString("sale_unit"),
            rs.getBigDecimal("package_quantity")
        );
    }

    public record CartRow(
        long id,
        Long customerAccountId,
        String guestTokenHash,
        String status,
        Long mergedIntoCartId,
        long version,
        OffsetDateTime lastSeenAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}

    public record ItemRow(
        long skuId,
        String skuCode,
        String productSlug,
        String productName,
        String brand,
        int quantity,
        BigDecimal observedUnitPrice,
        BigDecimal observedStockQuantity,
        BigDecimal currentUnitPrice,
        BigDecimal currentStockQuantity,
        String currency,
        boolean sellable,
        String imageUrl,
        String saleUnit,
        BigDecimal packageQuantity
    ) {}
}
