package com.harf29.commerce.order;

import java.time.OffsetDateTime;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import com.harf29.commerce.checkout.CheckoutDraftRepository;
import com.harf29.commerce.notification.NotificationService;
import com.harf29.commerce.pricing.PricingService;
import java.util.Map;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationExpiryService {
    private final InventoryReservationRepository reservations;
    private final OrderRepository orders;
    private final OrderHistoryRepository history;
    private final CheckoutDraftRepository drafts;
    private final NotificationService notifications;
    private final PricingService pricing;

    public ReservationExpiryService(
        InventoryReservationRepository reservations,
        OrderRepository orders,
        OrderHistoryRepository history,
        CheckoutDraftRepository drafts,
        NotificationService notifications,
        PricingService pricing
    ) {
        this.reservations = reservations;
        this.orders = orders;
        this.history = history;
        this.drafts = drafts;
        this.notifications = notifications;
        this.pricing = pricing;
    }

    @Transactional
    public int expireDue(int limit) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        var orderIds = orders.claimExpiredAwaitingPayment(now, Math.max(1, limit));
        int expiredOrders = 0;

        for (long orderId : orderIds) {
            reservations.expireAllHeld(orderId, now);
            orders.markExpired(orderId);
            pricing.releaseCoupon("order:" + orders.lock(orderId).orderKey());
            history.addEvent(
                orderId,
                "RESERVATION_EXPIRED",
                "SYSTEM",
                "Ödeme süresi dolduğu için stok rezervasyonu serbest bırakıldı.",
                "{}"
            );
            notifications.enqueueOrderEvent(
                orderId,
                "ORDER_EXPIRED",
                "EXPIRED",
                Map.of()
            );
            drafts.close(orders.lock(orderId).checkoutDraftId(), now);
            expiredOrders++;
        }
        return expiredOrders;
    }
}
