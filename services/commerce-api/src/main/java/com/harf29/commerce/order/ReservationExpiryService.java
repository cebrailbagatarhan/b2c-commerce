package com.harf29.commerce.order;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationExpiryService {
    private final InventoryReservationRepository reservations;
    private final OrderRepository orders;

    public ReservationExpiryService(
        InventoryReservationRepository reservations,
        OrderRepository orders
    ) {
        this.reservations = reservations;
        this.orders = orders;
    }

    @Transactional
    public int expireDue(int limit) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        var orderIds = orders.claimExpiredAwaitingPayment(now, Math.max(1, limit));
        int expiredOrders = 0;

        for (long orderId : orderIds) {
            reservations.expireAllHeld(orderId, now);
            orders.markExpired(orderId);
            expiredOrders++;
        }
        return expiredOrders;
    }
}
