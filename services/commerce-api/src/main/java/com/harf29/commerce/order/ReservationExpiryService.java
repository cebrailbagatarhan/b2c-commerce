package com.harf29.commerce.order;

import java.time.OffsetDateTime;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationExpiryService {
    private final InventoryReservationRepository reservations;
    private final OrderRepository orders;
    private final OrderHistoryRepository history;

    public ReservationExpiryService(
        InventoryReservationRepository reservations,
        OrderRepository orders,
        OrderHistoryRepository history
    ) {
        this.reservations = reservations;
        this.orders = orders;
        this.history = history;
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
            expiredOrders++;
        }
        return expiredOrders;
    }
}
