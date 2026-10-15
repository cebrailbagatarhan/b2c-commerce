package com.harf29.commerce.checkout;

import com.harf29.commerce.account.CustomerAddress;
import com.harf29.commerce.account.CustomerAddressRepository;
import com.harf29.commerce.account.TokenCodec;
import com.harf29.commerce.cart.CartRepository;
import com.harf29.commerce.cart.CartRepository.CartRow;
import com.harf29.commerce.cart.CartRepository.ItemRow;
import com.harf29.commerce.checkout.CheckoutDraftRepository.Draft;
import com.harf29.commerce.pricing.PricingException;
import com.harf29.commerce.pricing.PricingService;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckoutService {
    private static final String STANDARD = "STANDARD";

    private final CheckoutDraftRepository drafts;
    private final CustomerAddressRepository addresses;
    private final CartRepository carts;
    private final PricingService pricing;
    private final CheckoutProperties properties;
    private final TokenCodec tokens;
    private final com.harf29.commerce.invoicing.BillingProfileRepository billingProfiles;
    private final tools.jackson.databind.ObjectMapper json;

    public CheckoutService(
        CheckoutDraftRepository drafts,
        CustomerAddressRepository addresses,
        CartRepository carts,
        PricingService pricing,
        CheckoutProperties properties,
        TokenCodec tokens,
        com.harf29.commerce.invoicing.BillingProfileRepository billingProfiles,
        tools.jackson.databind.ObjectMapper json
    ) {
        this.drafts = drafts;
        this.addresses = addresses;
        this.carts = carts;
        this.pricing = pricing;
        this.properties = properties;
        this.tokens = tokens;
        this.billingProfiles = billingProfiles;
        this.json = json;
    }

    @Transactional
    public CheckoutView get(long accountId) {
        Draft draft = ensureDraft(accountId);
        return buildView(draft, false);
    }

    @Transactional
    public CheckoutView saveAddresses(
        long accountId,
        long shippingAddressId,
        long billingAddressId
    ) {
        return saveAddresses(accountId, shippingAddressId, billingAddressId, null);
    }

    @Transactional
    public CheckoutView saveAddresses(long accountId, long shippingAddressId, long billingAddressId,
        com.harf29.commerce.invoicing.BillingProfile billingProfile) {
        requireAddress(accountId, shippingAddressId, "Teslimat adresi");
        requireAddress(accountId, billingAddressId, "Fatura adresi");
        Draft current = ensureDraft(accountId);
        var validProfile = com.harf29.commerce.invoicing.BillingProfile.validate(
            billingProfile == null ? billingProfiles.draft(current.id()) : billingProfile);
        Draft saved = drafts.saveAddresses(
            accountId,
            shippingAddressId,
            billingAddressId,
            expiry()
        );
        billingProfiles.save(saved.id(), validProfile);
        return buildView(saved, false);
    }

    @Transactional
    public CheckoutView saveDelivery(
        long accountId,
        String shippingMethod,
        String couponCode
    ) {
        Draft draft = ensureDraft(accountId);
        requireAddresses(draft);
        if (!STANDARD.equals(shippingMethod)) {
            throw new CheckoutException(HttpStatus.BAD_REQUEST, "Geçersiz teslimat yöntemi.");
        }

        Quote quote = quote(draft.cartId(), couponCode);
        String fingerprint = fingerprint(draft, quote);
        Draft saved = drafts.saveDelivery(
            accountId,
            STANDARD,
            couponCode,
            fingerprint,
            quote.grandTotal(),
            expiry()
        );
        return view(saved, quote, false, null, saved.quotedGrandTotal());
    }

    @Transactional
    public CheckoutView acceptTerms(
        long accountId,
        String requestedTermsVersion,
        boolean accepted
    ) {
        if (!accepted) {
            throw new CheckoutException(HttpStatus.BAD_REQUEST, "Koşullar kabul edilmelidir.");
        }
        if (!properties.termsConfigured()) {
            throw new CheckoutException(
                HttpStatus.CONFLICT,
                "Satış koşulu sürümü henüz yapılandırılmadı."
            );
        }
        if (!properties.getTermsVersion().equals(requestedTermsVersion)) {
            throw new CheckoutException(
                HttpStatus.CONFLICT,
                "Koşul sürümü değişti. Güncel metni tekrar onayla."
            );
        }

        Draft draft = ensureDraft(accountId);
        requireAddresses(draft);
        if (!STANDARD.equals(draft.shippingMethod()) || !"PAYMENT".equals(draft.step())) {
            throw new CheckoutException(
                HttpStatus.CONFLICT,
                "Teslimat adımı tamamlanmadan koşullar kabul edilemez."
            );
        }

        Quote current = quote(draft.cartId(), draft.couponCode());
        String currentFingerprint = fingerprint(draft, current);
        BigDecimal previousTotal = draft.quotedGrandTotal();

        if (draft.quoteFingerprint() == null
            || !draft.quoteFingerprint().equals(currentFingerprint)) {
            Draft refreshed = drafts.refreshQuote(
                accountId,
                currentFingerprint,
                current.grandTotal(),
                true,
                expiry()
            );
            return view(
                refreshed,
                current,
                true,
                "Sepet tutarı veya içeriği değişti. Güncel teklifi kontrol edip koşulları yeniden onayla.",
                previousTotal
            );
        }

        Draft acceptedDraft = drafts.acceptTerms(
            accountId,
            properties.getTermsVersion(),
            now(),
            expiry()
        );
        return view(acceptedDraft, current, false, null, previousTotal);
    }

    private CheckoutView buildView(Draft original, boolean forceChanged) {
        Quote quote = null;
        String pricingError = null;
        boolean quoteChanged = forceChanged;
        BigDecimal previousTotal = original.quotedGrandTotal();
        Draft draft = original;

        try {
            quote = quote(draft.cartId(), "PAYMENT".equals(draft.step()) ? draft.couponCode() : null);
            if ("PAYMENT".equals(draft.step())) {
                String currentFingerprint = fingerprint(draft, quote);
                if (draft.quoteFingerprint() == null
                    || !draft.quoteFingerprint().equals(currentFingerprint)) {
                    quoteChanged = true;
                    draft = drafts.refreshQuote(
                        draft.accountId(),
                        currentFingerprint,
                        quote.grandTotal(),
                        true,
                        expiry()
                    );
                }
            }
        } catch (PricingException | CheckoutException exception) {
            pricingError = exception.getMessage();
        }

        return view(
            draft,
            quote,
            quoteChanged,
            pricingError,
            previousTotal
        );
    }

    private CheckoutView view(
        Draft draft,
        Quote quote,
        boolean quoteChanged,
        String message,
        BigDecimal previousTotal
    ) {
        boolean termsAccepted = properties.termsConfigured()
            && properties.getTermsVersion().equals(draft.termsVersion())
            && draft.termsAcceptedAt() != null;

        boolean readyForPayment = "PAYMENT".equals(draft.step())
            && draft.shippingAddressId() != null
            && draft.billingAddressId() != null
            && STANDARD.equals(draft.shippingMethod())
            && quote != null
            && !quoteChanged
            && termsAccepted;

        BigDecimal standardFee = quote == null ? null : quote.shippingGross();
        List<ShippingOption> shippingOptions = List.of(
            new ShippingOption(
                STANDARD,
                "Standart teslimat",
                standardFee,
                null
            )
        );

        return new CheckoutView(
            draft.step(),
            draft.shippingAddressId(),
            draft.billingAddressId(),
            draft.shippingMethod(),
            draft.couponCode(),
            shippingOptions,
            quote,
            quoteChanged,
            previousTotal,
            message,
            properties.termsConfigured(),
            properties.termsConfigured() ? properties.getTermsVersion() : null,
            termsAccepted,
            readyForPayment,
            false,
            draft.expiresAt(),
            billingProfiles.draft(draft.id())
        );
    }

    private Draft ensureDraft(long accountId) {
        CartRow cart = carts.getOrCreateCustomer(accountId);
        if (carts.listItems(cart.id()).isEmpty()) {
            throw new CheckoutException(HttpStatus.CONFLICT, "Checkout için sepet boş olamaz.");
        }

        OffsetDateTime now = now();
        Draft existing = drafts.find(accountId).orElse(null);
        if (existing == null) {
            return drafts.create(accountId, cart.id(), expiry());
        }
        if (existing.cartId() != cart.id() || existing.expiresAt().isBefore(now)) {
            return drafts.reset(accountId, cart.id(), expiry());
        }
        return drafts.touch(accountId, expiry());
    }

    private Quote quote(long cartId, String couponCode) {
        List<ItemRow> items = carts.listItems(cartId);
        if (items.isEmpty()) {
            throw new CheckoutException(HttpStatus.CONFLICT, "Checkout için sepet boş olamaz.");
        }
        return pricing.quote(
            items.stream()
                .map(item -> new QuoteLineInput(
                    item.skuCode(),
                    BigDecimal.valueOf(item.quantity())
                ))
                .toList(),
            couponCode
        );
    }

    private String fingerprint(Draft draft, Quote quote) {
        requireAddresses(draft);
        CartRow cart = carts.lock(draft.cartId());
        StringBuilder payload = new StringBuilder()
            .append(cart.id()).append('|')
            .append(cart.version()).append('|')
            .append(quote.currency()).append('|')
            .append(quote.grandTotal()).append('|')
            .append(quote.shippingGross()).append('|')
            .append(quote.discount()).append('|')
            .append(tokens.sha256(json.writeValueAsString(requireAddress(
                draft.accountId(), draft.shippingAddressId(), "Teslimat adresi")))).append('|')
            .append(tokens.sha256(json.writeValueAsString(requireAddress(
                draft.accountId(), draft.billingAddressId(), "Fatura adresi")))).append('|');

        quote.lines().forEach(line ->
            payload.append(line.skuCode()).append(':')
                .append(line.quantity()).append(':')
                .append(line.unitGross()).append(':')
                .append(line.vatRate()).append(':')
                .append(line.net()).append(':')
                .append(line.vat()).append(':')
                .append(line.gross()).append(':')
                .append(line.promotionId() == null ? "-" : line.promotionId()).append(':')
                .append(line.promotionDiscount()).append('|')
        );
        return tokens.sha256(payload.toString());
    }

    private CustomerAddress requireAddress(long accountId, long addressId, String label) {
        return addresses.find(accountId, addressId)
            .orElseThrow(() -> new CheckoutException(
                HttpStatus.BAD_REQUEST,
                label + " bulunamadı veya bu hesaba ait değil."
            ));
    }

    private void requireAddresses(Draft draft) {
        if (draft.shippingAddressId() == null || draft.billingAddressId() == null) {
            throw new CheckoutException(
                HttpStatus.CONFLICT,
                "Teslimat ve fatura adresi seçilmelidir."
            );
        }
        requireAddress(draft.accountId(), draft.shippingAddressId(), "Teslimat adresi");
        requireAddress(draft.accountId(), draft.billingAddressId(), "Fatura adresi");
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private OffsetDateTime expiry() {
        return now().plusHours(Math.max(1, properties.getDraftTtlHours()));
    }

    public record ShippingOption(
        String code,
        String label,
        BigDecimal feeGross,
        String estimatedDeliveryText
    ) {}

    public record CheckoutView(
        String step,
        Long shippingAddressId,
        Long billingAddressId,
        String shippingMethod,
        String couponCode,
        List<ShippingOption> shippingOptions,
        Quote quote,
        boolean quoteChanged,
        BigDecimal previousQuotedGrandTotal,
        String message,
        boolean termsConfigured,
        String termsVersion,
        boolean termsAccepted,
        boolean readyForPayment,
        boolean paymentProviderReady,
        OffsetDateTime expiresAt,
        com.harf29.commerce.invoicing.BillingProfile billingProfile
    ) {}
}
