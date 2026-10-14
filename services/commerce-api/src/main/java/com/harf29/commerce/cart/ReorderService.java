package com.harf29.commerce.cart;

import com.harf29.commerce.cart.CartService.CartLine;
import com.harf29.commerce.cart.CartService.CartView;
import com.harf29.commerce.orderhistory.OrderHistoryException;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import com.harf29.commerce.orderhistory.OrderHistoryRepository.OrderLineRow;
import com.harf29.commerce.pricing.CatalogPriceRepository;
import com.harf29.commerce.pricing.CatalogPriceRepository.SkuPrice;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Adds the SKUs of a past order to the customer's current cart. Prices and stock always come from
 * the live catalog through {@link CartService}; the order snapshot only supplies SKU and quantity.
 * Each line is its own cart transaction so one rejected line never rolls back the others.
 */
@Service
public class ReorderService {
    private final OrderHistoryRepository orders;
    private final CartService carts;
    private final CatalogPriceRepository catalog;
    private final CartProperties properties;

    public ReorderService(
        OrderHistoryRepository orders,
        CartService carts,
        CatalogPriceRepository catalog,
        CartProperties properties
    ) {
        this.orders = orders;
        this.carts = carts;
        this.catalog = catalog;
        this.properties = properties;
    }

    public ReorderResult reorder(long accountId, String orderKey) {
        var order = orders.findOwned(accountId, orderKey)
            .orElseThrow(() -> new OrderHistoryException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));

        Map<String, Wanted> wanted = new LinkedHashMap<>();
        for (OrderLineRow line : orders.lines(order.id())) {
            int quantity = line.quantity() == null ? 0 : line.quantity().setScale(0, RoundingMode.CEILING).intValue();
            if (quantity < 1) continue;
            wanted.merge(
                line.skuCode(),
                new Wanted(line.skuCode(), line.productName(), quantity),
                (a, b) -> new Wanted(a.skuCode(), a.productName(), a.quantity() + b.quantity())
            );
        }

        Map<String, Integer> inCart = new HashMap<>();
        for (CartLine line : carts.get(accountId, null).items()) {
            inCart.put(line.skuCode(), line.quantity());
        }

        List<Outcome> added = new ArrayList<>();
        List<Outcome> reduced = new ArrayList<>();
        List<Outcome> skipped = new ArrayList<>();

        for (Wanted line : wanted.values()) {
            SkuPrice sku = catalog.findSellableSku(line.skuCode()).orElse(null);
            if (sku == null) {
                skipped.add(new Outcome(line.skuCode(), line.productName(), line.quantity(), 0, "UNAVAILABLE"));
                continue;
            }
            int existing = inCart.getOrDefault(line.skuCode(), 0);
            int stockWhole = sku.stockQuantity()
                .setScale(0, RoundingMode.FLOOR)
                .min(BigDecimal.valueOf(Integer.MAX_VALUE))
                .intValue();
            int stockLeft = stockWhole - existing;
            int limitLeft = properties.getMaxLineQuantity() - existing;
            int toAdd = Math.min(line.quantity(), Math.min(stockLeft, limitLeft));
            if (toAdd < 1) {
                String reason = stockLeft < 1 ? "OUT_OF_STOCK" : "LINE_LIMIT";
                skipped.add(new Outcome(line.skuCode(), line.productName(), line.quantity(), 0, reason));
                continue;
            }
            try {
                carts.add(accountId, null, line.skuCode(), toAdd);
            } catch (CartException exception) {
                skipped.add(new Outcome(line.skuCode(), line.productName(), line.quantity(), 0, "CART_FULL"));
                continue;
            }
            inCart.put(line.skuCode(), existing + toAdd);
            if (toAdd < line.quantity()) {
                String reason = stockLeft <= limitLeft ? "STOCK_LIMITED" : "LINE_LIMIT";
                reduced.add(new Outcome(line.skuCode(), line.productName(), line.quantity(), toAdd, reason));
            } else {
                added.add(new Outcome(line.skuCode(), line.productName(), line.quantity(), toAdd, null));
            }
        }

        return new ReorderResult(added, reduced, skipped, carts.get(accountId, null));
    }

    private record Wanted(String skuCode, String productName, int quantity) {}

    public record Outcome(String skuCode, String productName, int requested, int quantity, String reason) {}

    public record ReorderResult(
        List<Outcome> added,
        List<Outcome> reduced,
        List<Outcome> skipped,
        CartView cart
    ) {}
}
