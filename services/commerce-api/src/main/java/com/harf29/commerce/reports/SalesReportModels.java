package com.harf29.commerce.reports;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Response and query types of the admin sales reports. Everything here is aggregate: no
 * customer identifier, e-mail or name ever appears in a report.
 */
public final class SalesReportModels {
    private SalesReportModels() {}

    public static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");
    public static final int MAX_DAYS = 366;
    public static final int DEFAULT_TOP = 10;
    public static final int MAX_TOP = 50;

    public enum Grouping {
        DAY("day"), WEEK("week"), MONTH("month");

        final String unit;

        Grouping(String unit) { this.unit = unit; }

        public static Grouping parse(String value) {
            if (value == null || value.isBlank()) return DAY;
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gruplama day, week veya month olmalıdır.");
            }
        }

        /** First local day of the period that contains {@code date} (weeks start on Monday). */
        public LocalDate periodStart(LocalDate date) {
            return switch (this) {
                case DAY -> date;
                case WEEK -> date.minusDays(date.getDayOfWeek().getValue() - 1L);
                case MONTH -> date.withDayOfMonth(1);
            };
        }

        public LocalDate next(LocalDate periodStart) {
            return switch (this) {
                case DAY -> periodStart.plusDays(1);
                case WEEK -> periodStart.plusWeeks(1);
                case MONTH -> periodStart.plusMonths(1);
            };
        }
    }

    /** Validated range: [from 00:00, to + 1 day 00:00) in Europe/Istanbul. */
    public record Query(LocalDate from, LocalDate to, Grouping grouping, int top) {
        public static Query of(LocalDate from, LocalDate to, String grouping, Integer top) {
            if (from == null || to == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Başlangıç ve bitiş tarihi zorunludur.");
            }
            if (to.isBefore(from)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bitiş tarihi başlangıçtan önce olamaz.");
            }
            if (java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tarih aralığı en fazla " + MAX_DAYS + " gün olabilir.");
            }
            int n = top == null ? DEFAULT_TOP : top;
            if (n < 1 || n > MAX_TOP) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "İlk N değeri 1 ile " + MAX_TOP + " arasında olmalıdır.");
            }
            return new Query(from, to, Grouping.parse(grouping), n);
        }

        public Instant start() { return from.atStartOfDay(ZONE).toInstant(); }

        public Instant endExclusive() { return to.plusDays(1).atStartOfDay(ZONE).toInstant(); }

        public Meta meta() { return new Meta(from, to, grouping.name().toLowerCase(Locale.ROOT), ZONE.getId(), top); }
    }

    public record Meta(LocalDate from, LocalDate to, String group, String timeZone, int top) {}

    /** Money is TRY. gross = grand total (KDV dahil, indirim sonrası, kargo dahil). */
    public record Totals(
        long orders,
        BigDecimal merchandise,
        BigDecimal discount,
        BigDecimal shipping,
        BigDecimal net,
        BigDecimal tax,
        BigDecimal gross,
        BigDecimal averageOrderValue,
        BigDecimal averageNetOrderValue,
        /** Part of {@code discount} given by automatic promotions (the rest is coupon discount). */
        BigDecimal promotionDiscount
    ) {}

    public record Period(
        LocalDate periodStart,
        long orders,
        BigDecimal merchandise,
        BigDecimal discount,
        BigDecimal shipping,
        BigDecimal net,
        BigDecimal tax,
        BigDecimal gross,
        BigDecimal averageOrderValue,
        long newCustomers,
        long returningCustomers,
        BigDecimal promotionDiscount
    ) {}

    public record Customers(long newCustomers, long returningCustomers, long total) {}

    public record Overview(
        Meta meta,
        Totals totals,
        List<Period> series,
        Customers customers,
        Map<String, Long> excludedOrders
    ) {}

    public record DimensionRow(
        Long id,
        String code,
        String label,
        boolean other,
        BigDecimal quantity,
        Long orders,
        BigDecimal merchandise,
        BigDecimal discount,
        BigDecimal net,
        BigDecimal tax,
        BigDecimal gross,
        BigDecimal sharePercent
    ) {}

    public record Dimension(
        Meta meta,
        String dimension,
        BigDecimal gross,
        int groupCount,
        List<DimensionRow> rows
    ) {}

    public record CouponRow(
        String code,
        String discountType,
        BigDecimal discountValue,
        long orders,
        BigDecimal discount,
        BigDecimal merchandise,
        BigDecimal net,
        BigDecimal gross,
        BigDecimal averageDiscount
    ) {}

    public record Coupons(
        Meta meta,
        long paidOrders,
        long couponOrders,
        BigDecimal couponOrderSharePercent,
        BigDecimal totalDiscount,
        List<CouponRow> rows
    ) {}

    /** Aggregate per promotion rule, from the order snapshots (name as it was shown to customers). */
    public record PromotionRow(
        Long promotionId,
        String name,
        String type,
        long orders,
        BigDecimal discount,
        BigDecimal averageDiscount
    ) {}

    public record Promotions(
        Meta meta,
        long paidOrders,
        long promotionOrders,
        BigDecimal promotionOrderSharePercent,
        BigDecimal totalDiscount,
        List<PromotionRow> rows
    ) {}

    public record ReturnRow(
        Long id,
        String code,
        String label,
        BigDecimal soldQuantity,
        BigDecimal returnedQuantity,
        BigDecimal returnRatePercent
    ) {}

    public record Returns(
        Meta meta,
        String dimension,
        BigDecimal soldQuantity,
        BigDecimal returnedQuantity,
        BigDecimal returnRatePercent,
        List<ReturnRow> rows
    ) {}
}
