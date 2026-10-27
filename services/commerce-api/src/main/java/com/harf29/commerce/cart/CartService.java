package com.harf29.commerce.cart;

import com.harf29.commerce.cart.CartRepository.CartRow;
import com.harf29.commerce.cart.CartRepository.ItemRow;
import com.harf29.commerce.pricing.CatalogPriceRepository;
import com.harf29.commerce.pricing.CatalogPriceRepository.SkuPrice;
import com.harf29.commerce.pricing.PricingException;
import com.harf29.commerce.pricing.PricingService;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import java.math.BigDecimal;
import java.util.List;
import java.util.HashSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CartService {
    private final CartRepository carts;
    private final CatalogPriceRepository catalog;
    private final PricingService pricing;
    private final CartProperties properties;

    public CartService(
        CartRepository carts,
        CatalogPriceRepository catalog,
        PricingService pricing,
        CartProperties properties
    ) {
        this.carts = carts;
        this.catalog = catalog;
        this.pricing = pricing;
        this.properties = properties;
    }

    public boolean hasOpenGuest(String guestTokenHash) {
        return carts.findOpenGuest(guestTokenHash).isPresent();
    }

    @Transactional
    public CartView get(Long customerId, String guestTokenHash) {
        CartRow cart;
        if (customerId != null) {
            mergeGuest(customerId, guestTokenHash);
            cart = carts.getOrCreateCustomer(customerId);
        } else if (guestTokenHash != null) {
            cart = carts.findOpenGuest(guestTokenHash).orElse(null);
        } else {
            cart = null;
        }
        return view(cart, guestTokenHash);
    }

    @Transactional
    public CartView add(
        Long customerId,
        String guestTokenHash,
        String skuCode,
        int quantity
    ) {
        if (quantity < 1 || quantity > properties.getMaxLineQuantity()) {
            throw new CartException("Eklenecek adet 1 ile " + properties.getMaxLineQuantity() + " arasında olmalıdır.");
        }
        CartRow cart = resolveForMutation(customerId, guestTokenHash);
        carts.lock(cart.id());

        SkuPrice sku = sellableSku(skuCode);
        ItemRow existing = carts.findItem(cart.id(), sku.skuId()).orElse(null);
        int desired = (existing == null ? 0 : existing.quantity()) + quantity;
        validateQuantity(desired);
        validateStock(sku, desired);

        if (existing == null && carts.distinctItemCount(cart.id()) >= properties.getMaxDistinctItems()) {
            throw new CartException("Sepette en fazla " + properties.getMaxDistinctItems() + " farklı ürün olabilir.");
        }

        carts.insertOrSetQuantity(
            cart.id(),
            sku.skuId(),
            desired,
            sku.publicPrice(),
            sku.stockQuantity()
        );
        return view(carts.lock(cart.id()), guestTokenHash);
    }

    @Transactional
    public CartView setQuantity(
        Long customerId,
        String guestTokenHash,
        String skuCode,
        int quantity
    ) {
        if (quantity < 0 || quantity > properties.getMaxLineQuantity()) {
            throw new CartException("Adet 0 ile " + properties.getMaxLineQuantity() + " arasında olmalıdır.");
        }

        CartRow cart = resolveExisting(customerId, guestTokenHash);
        if (cart == null) return empty();

        carts.lock(cart.id());
        ItemRow existing = carts.listItems(cart.id()).stream()
            .filter(item -> item.skuCode().equals(skuCode))
            .findFirst()
            .orElse(null);

        if (existing == null) {
            if (quantity == 0) return view(cart, guestTokenHash);
            SkuPrice sku = sellableSku(skuCode);
            validateStock(sku, quantity);
            if (carts.distinctItemCount(cart.id()) >= properties.getMaxDistinctItems()) {
                throw new CartException("Sepette en fazla " + properties.getMaxDistinctItems() + " farklı ürün olabilir.");
            }
            carts.insertOrSetQuantity(
                cart.id(),
                sku.skuId(),
                quantity,
                sku.publicPrice(),
                sku.stockQuantity()
            );
            return view(carts.lock(cart.id()), guestTokenHash);
        }

        if (quantity == 0) {
            carts.removeItem(cart.id(), existing.skuId());
            return view(carts.lock(cart.id()), guestTokenHash);
        }

        SkuPrice sku = sellableSku(skuCode);
        validateQuantity(quantity);
        validateStock(sku, quantity);
        carts.insertOrSetQuantity(
            cart.id(),
            existing.skuId(),
            quantity,
            existing.observedUnitPrice(),
            existing.observedStockQuantity()
        );
        return view(carts.lock(cart.id()), guestTokenHash);
    }

    @Transactional
    public CartView remove(Long customerId, String guestTokenHash, String skuCode) {
        CartRow cart = resolveExisting(customerId, guestTokenHash);
        if (cart == null) return empty();

        carts.lock(cart.id());
        carts.listItems(cart.id()).stream()
            .filter(item -> item.skuCode().equals(skuCode))
            .findFirst()
            .ifPresent(item -> carts.removeItem(cart.id(), item.skuId()));
        return view(carts.lock(cart.id()), guestTokenHash);
    }

    @Transactional
    public CartView clear(Long customerId, String guestTokenHash) {
        CartRow cart = resolveExisting(customerId, guestTokenHash);
        if (cart == null) return empty();
        carts.lock(cart.id());
        carts.clear(cart.id());
        return view(carts.lock(cart.id()), guestTokenHash);
    }

    @Transactional
    public void mergeGuest(long customerId, String guestTokenHash) {
        if (guestTokenHash == null || guestTokenHash.isBlank()) return;

        CartRow guest = carts.lockOpenGuest(guestTokenHash).orElse(null);
        if (guest == null) return;

        CartRow customer = carts.getOrCreateCustomer(customerId);
        carts.lock(customer.id());

        List<ItemRow> guestItems = carts.listItems(guest.id());
        var mergedSkus = new HashSet<Long>();
        carts.listItems(customer.id()).forEach(item -> mergedSkus.add(item.skuId()));
        guestItems.forEach(item -> mergedSkus.add(item.skuId()));
        // Leave both carts intact and usable until the customer makes room.
        if (mergedSkus.size() > properties.getMaxDistinctItems()) return;

        for (ItemRow source : guestItems) {
            carts.mergeItem(customer.id(), source, properties.getMaxLineQuantity());
        }
        carts.markMerged(guest.id(), customer.id());
    }

    private CartRow resolveForMutation(Long customerId, String guestTokenHash) {
        if (customerId != null) {
            mergeGuest(customerId, guestTokenHash);
            return carts.getOrCreateCustomer(customerId);
        }
        if (guestTokenHash == null || guestTokenHash.isBlank()) {
            throw new IllegalStateException("Guest cart token hash is required for mutation.");
        }
        return carts.findOpenGuest(guestTokenHash)
            .orElseGet(() -> carts.createGuest(guestTokenHash));
    }

    private CartRow resolveExisting(Long customerId, String guestTokenHash) {
        if (customerId != null) {
            mergeGuest(customerId, guestTokenHash);
            return carts.getOrCreateCustomer(customerId);
        }
        return carts.findOpenGuest(guestTokenHash).orElse(null);
    }

    private SkuPrice sellableSku(String skuCode) {
        if (skuCode == null || skuCode.isBlank()) {
            throw new CartException("SKU kodu zorunludur.");
        }
        return catalog.findSellableSku(skuCode.trim())
            .orElseThrow(() -> new CartException("Ürün satışa açık değil: " + skuCode));
    }

    private void validateQuantity(int quantity) {
        if (quantity < 1 || quantity > properties.getMaxLineQuantity()) {
            throw new CartException("Adet 1 ile " + properties.getMaxLineQuantity() + " arasında olmalıdır.");
        }
    }

    private void validateStock(SkuPrice sku, int quantity) {
        if (sku.stockQuantity().compareTo(BigDecimal.valueOf(quantity)) < 0) {
            throw new CartException("Yetersiz stok: " + sku.skuCode());
        }
    }

    private CartView view(CartRow cart, String guestTokenHash) {
        if (cart == null) return empty();

        List<ItemRow> rows = carts.listItems(cart.id());
        List<CartLine> lines = rows.stream().map(this::line).toList();
        Quote quote = null;
        String pricingError = null;

        if (!rows.isEmpty()) {
            try {
                quote = pricing.quote(
                    rows.stream()
                        .map(item -> new QuoteLineInput(item.skuCode(), BigDecimal.valueOf(item.quantity())))
                        .toList(),
                    null
                );
            } catch (PricingException exception) {
                pricingError = exception.getMessage();
            }
        }

        int itemCount = rows.stream().mapToInt(ItemRow::quantity).sum();
        boolean hasChanges = lines.stream().anyMatch(line ->
            line.priceChanged() || line.stockChanged() || !line.available()
        );

        return new CartView(
            cart.customerAccountId() == null ? "GUEST" : "CUSTOMER",
            cart.version(),
            lines,
            itemCount,
            quote,
            hasChanges,
            pricingError,
            cart.customerAccountId() != null && carts.findOpenGuest(guestTokenHash).isPresent()
        );
    }

    private CartLine line(ItemRow item) {
        boolean priceChanged = item.currentUnitPrice() == null
            || item.observedUnitPrice().compareTo(item.currentUnitPrice()) != 0;
        boolean stockChanged = item.currentStockQuantity() == null
            || item.observedStockQuantity().compareTo(item.currentStockQuantity()) != 0
            || item.currentStockQuantity().compareTo(BigDecimal.valueOf(item.quantity())) < 0;
        boolean available = item.sellable()
            && item.currentUnitPrice() != null
            && item.currentStockQuantity() != null
            && item.currentStockQuantity().compareTo(BigDecimal.valueOf(item.quantity())) >= 0;

        return new CartLine(
            item.skuCode(),
            item.productSlug(),
            item.productName(),
            item.brand(),
            item.quantity(),
            item.observedUnitPrice(),
            item.currentUnitPrice(),
            item.currentStockQuantity(),
            item.currency(),
            item.imageUrl(),
            priceChanged,
            stockChanged,
            available,
            item.saleUnit(),
            item.packageQuantity()
        );
    }

    private CartView empty() {
        return new CartView("GUEST", 0, List.of(), 0, null, false, null, false);
    }

    public record CartLine(
        String skuCode,
        String productSlug,
        String productName,
        String brand,
        int quantity,
        BigDecimal observedUnitPrice,
        BigDecimal currentUnitPrice,
        BigDecimal availableStock,
        String currency,
        String imageUrl,
        boolean priceChanged,
        boolean stockChanged,
        boolean available,
        String saleUnit,
        BigDecimal packageQuantity
    ) {}

    public record CartView(
        String ownerType,
        long version,
        List<CartLine> items,
        int itemCount,
        Quote quote,
        boolean hasChanges,
        String pricingError,
        boolean mergePending
    ) {}
}
