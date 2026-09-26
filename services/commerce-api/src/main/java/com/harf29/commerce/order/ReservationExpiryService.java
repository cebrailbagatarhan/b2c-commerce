package com.harf29.commerce.order;

import java.time.OffsetDateTime;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import com.harf29.commerce.checkout.CheckoutDraftRepository;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationExpiryService {
    private final InventoryReservationRepository reservations;
    private final OrderRepository orders;
    private final OrderHistoryRepository history;
    private final CheckoutDraftRepository drafts;

    public ReservationExpiryService(
        InventoryReservationRepository reservations,
        OrderRepository orders,
        OrderHistoryRepository history,
        CheckoutDraftRepository drafts
    ) {
        this.reservations = reservations;
        this.orders = orders;
        this.history = history;
        this.drafts = drafts;
    }

    @Transactional
    public int expireDue(int limit) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        var orderIds = orders.claimExpiredAwaitingPayment(now, Math.max(1, limit));
        int expiredOrders = 0;

        for (long orderId : orderIds) {
            reservations.expireAllHeld(orderId, now);
            orders.markExpired(orderId);
            history.addEvent(
                orderId,
                "RESERVATION_EXPIRED",
                "SYSTEM",
                "Ödeme süresi dolduğu için stok rezervasyonu serbest bırakıldı.",
                "{}"
            );
            drafts.close(orders.lock(orderId).checkoutDraftId(), now);
            expiredOrders++;
        }
        return expiredOrders;
    }
}
