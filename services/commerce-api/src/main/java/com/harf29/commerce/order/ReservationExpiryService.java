package com.harf29.commerce.order;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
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
        var orderIds = new LinkedHashSet<>(reservations.expireDue(now, Math.max(1, limit)));
        int expiredOrders = 0;

        for (long orderId : orderIds) {
            var order = orders.lock(orderId);
            if ("AWAITING_PAYMENT".equals(order.status())) {
                reservations.expireAllHeld(orderId, now);
                orders.markExpired(orderId);
                expiredOrders++;
            }
        }
        return expiredOrders;
    }
}
