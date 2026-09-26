package com.harf29.commerce.operations;

import com.harf29.commerce.notification.NotificationOutboxRepository;
import com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminOperationsController {
    private final OperationsAnalyticsRepository analytics;
    private final ForecastService forecasts;
    private final NotificationOutboxRepository notifications;

    public AdminOperationsController(
        OperationsAnalyticsRepository analytics,
        ForecastService forecasts,
        NotificationOutboxRepository notifications
    ) {
        this.analytics = analytics;
        this.forecasts = forecasts;
        this.notifications = notifications;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public OperationsAnalyticsRepository.Overview overview() {
        return analytics.overview();
    }

    @GetMapping("/members")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public List<OperationsAnalyticsRepository.MemberRow> members(
        @RequestParam(defaultValue = "100") int limit
    ) {
        return analytics.members(limit);
    }

    @GetMapping("/members/{accountId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public MemberDetail member(@PathVariable long accountId) {
        var member = analytics.member(accountId)
            .orElseThrow(() -> new AdminOperationsNotFoundException());
        return new MemberDetail(
            member,
            analytics.accessEvents(accountId, 100),
            analytics.orders((int) accountId, 100)
        );
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT','WAREHOUSE')")
    public List<OperationsAnalyticsRepository.OrderOpsRow> orders(
        @RequestParam(defaultValue = "100") int limit
    ) {
        return analytics.orders(null, limit);
    }

    @GetMapping("/notifications")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public List<NotificationRow> notifications(
        @RequestParam(defaultValue = "100") int limit
    ) {
        return notifications.recent(limit).stream()
            .map(NotificationRow::from)
            .toList();
    }

    @GetMapping("/analytics/sales-forecast")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public ForecastService.SalesForecast salesForecast() {
        return forecasts.salesForecast();
    }

    @GetMapping("/analytics/demand-forecast")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE')")
    public List<ForecastService.DemandForecast> demandForecast(
        @RequestParam(defaultValue = "100") int limit
    ) {
        return forecasts.demandForecast(limit);
    }

    public record MemberDetail(
        OperationsAnalyticsRepository.MemberRow member,
        List<OperationsAnalyticsRepository.AccessEventRow> accessEvents,
        List<OperationsAnalyticsRepository.OrderOpsRow> orders
    ) {}

    public record NotificationRow(
        long id,
        String eventKey,
        Long accountId,
        String recipientEmail,
        String templateKey,
        String status,
        int attempts,
        java.time.OffsetDateTime availableAt,
        java.time.OffsetDateTime sentAt,
        String lastError,
        java.time.OffsetDateTime createdAt
    ) {
        static NotificationRow from(OutboxItem item) {
            return new NotificationRow(
                item.id(),
                item.eventKey(),
                item.accountId(),
                item.recipientEmail(),
                item.templateKey(),
                item.status(),
                item.attempts(),
                item.availableAt(),
                item.sentAt(),
                item.lastError(),
                item.createdAt()
            );
        }
    }

    @ResponseStatus(HttpStatus.NOT_FOUND)
    static class AdminOperationsNotFoundException extends RuntimeException {}
}
