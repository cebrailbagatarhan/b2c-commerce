package com.harf29.commerce.operations;

import com.harf29.commerce.operations.OperationsAnalyticsRepository.DailySalesRow;
import com.harf29.commerce.operations.OperationsAnalyticsRepository.DemandFactRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class ForecastService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Europe/Istanbul");

    private final OperationsAnalyticsRepository repository;

    public ForecastService(OperationsAnalyticsRepository repository) {
        this.repository = repository;
    }

    public SalesForecast salesForecast() {
        List<DailySalesRow> rows = repository.dailySales(60);
        if (rows.isEmpty()) {
            return SalesForecast.insufficient("Ödenmiş sipariş verisi yok.");
        }

        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        LocalDate first = rows.getFirst().day();
        int sampleDays = (int) Math.min(
            30,
            Math.max(1, ChronoUnit.DAYS.between(first, today) + 1)
        );

        Map<LocalDate, DailySalesRow> byDay = new HashMap<>();
        rows.forEach(row -> byDay.put(row.day(), row));

        Window last7 = window(byDay, today.minusDays(6), today);
        Window previous7 = window(byDay, today.minusDays(13), today.minusDays(7));
        Window last30 = window(byDay, today.minusDays(sampleDays - 1L), today);

        long paidOrders30 = last30.orders();
        if (sampleDays < 7 || paidOrders30 < 5) {
            return new SalesForecast(
                "INSUFFICIENT",
                "weighted_moving_average_7_30",
                sampleDays,
                paidOrders30,
                last7.revenue(),
                last30.revenue(),
                null,
                null,
                null,
                "En az 7 gün ve 5 ödenmiş sipariş olmadan tahmin yayınlanmaz."
            );
        }

        BigDecimal avg7Revenue = divide(last7.revenue(), 7);
        BigDecimal avg30Revenue = divide(last30.revenue(), sampleDays);
        BigDecimal expectedDailyRevenue = avg7Revenue.multiply(new BigDecimal("0.70"))
            .add(avg30Revenue.multiply(new BigDecimal("0.30")));

        BigDecimal avg7Orders = BigDecimal.valueOf(last7.orders())
            .divide(BigDecimal.valueOf(7), 4, RoundingMode.HALF_UP);
        BigDecimal avg30Orders = BigDecimal.valueOf(last30.orders())
            .divide(BigDecimal.valueOf(sampleDays), 4, RoundingMode.HALF_UP);
        BigDecimal expectedDailyOrders = avg7Orders.multiply(new BigDecimal("0.70"))
            .add(avg30Orders.multiply(new BigDecimal("0.30")));

        BigDecimal trendPercent = previous7.revenue().signum() == 0
            ? null
            : last7.revenue()
                .divide(previous7.revenue(), 6, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(BigDecimal.valueOf(100))
                .setScale(1, RoundingMode.HALF_UP);

        String quality = paidOrders30 >= 100 && sampleDays >= 30
            ? "HIGH"
            : paidOrders30 >= 20 && sampleDays >= 14 ? "MEDIUM" : "LOW";

        return new SalesForecast(
            quality,
            "weighted_moving_average_7_30",
            sampleDays,
            paidOrders30,
            last7.revenue().setScale(2, RoundingMode.HALF_UP),
            last30.revenue().setScale(2, RoundingMode.HALF_UP),
            expectedDailyRevenue.multiply(BigDecimal.valueOf(7)).setScale(2, RoundingMode.HALF_UP),
            expectedDailyRevenue.multiply(BigDecimal.valueOf(30)).setScale(2, RoundingMode.HALF_UP),
            expectedDailyOrders.multiply(BigDecimal.valueOf(7)).setScale(1, RoundingMode.HALF_UP),
            trendPercent == null
                ? "Önceki 7 günlük karşılaştırma için yeterli ciro yok."
                : "Son 7 günün önceki 7 güne ciro değişimi: %" + trendPercent
        );
    }

    public List<DemandForecast> demandForecast(int limit) {
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        return repository.demandFacts(limit).stream()
            .map(fact -> demand(fact, today))
            .toList();
    }

    private DemandForecast demand(DemandFactRow fact, LocalDate today) {
        LocalDate first = fact.firstPaidAt().atZoneSameInstant(BUSINESS_ZONE).toLocalDate();
        int sampleDays = (int) Math.min(
            30,
            Math.max(1, ChronoUnit.DAYS.between(first, today) + 1)
        );
        boolean enough = sampleDays >= 7
            && fact.units30d().compareTo(new BigDecimal("3")) >= 0
            && fact.paidOrders30d() >= 2;

        if (!enough) {
            return new DemandForecast(
                fact.skuCode(),
                fact.productName(),
                "INSUFFICIENT",
                sampleDays,
                fact.units7d(),
                fact.units30d(),
                fact.stockQuantity(),
                null,
                null,
                null,
                "UNKNOWN"
            );
        }

        int denom7 = Math.min(sampleDays, 7);
        BigDecimal daily7 = divide(fact.units7d(), denom7);
        BigDecimal daily30 = divide(fact.units30d(), sampleDays);
        BigDecimal expectedDaily = daily7.multiply(new BigDecimal("0.70"))
            .add(daily30.multiply(new BigDecimal("0.30")));
        BigDecimal next7 = expectedDaily.multiply(BigDecimal.valueOf(7))
            .setScale(2, RoundingMode.HALF_UP);
        BigDecimal cover = expectedDaily.signum() == 0
            ? null
            : fact.stockQuantity().divide(expectedDaily, 1, RoundingMode.HALF_UP);

        String risk = cover == null
            ? "UNKNOWN"
            : cover.compareTo(BigDecimal.valueOf(7)) < 0
                ? "HIGH"
                : cover.compareTo(BigDecimal.valueOf(14)) < 0 ? "MEDIUM" : "LOW";

        String quality = fact.paidOrders30d() >= 20 && sampleDays >= 21
            ? "MEDIUM"
            : "LOW";

        return new DemandForecast(
            fact.skuCode(),
            fact.productName(),
            quality,
            sampleDays,
            fact.units7d(),
            fact.units30d(),
            fact.stockQuantity(),
            next7,
            expectedDaily.setScale(3, RoundingMode.HALF_UP),
            cover,
            risk
        );
    }

    private Window window(Map<LocalDate, DailySalesRow> byDay, LocalDate start, LocalDate end) {
        BigDecimal revenue = BigDecimal.ZERO;
        long orders = 0;
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            DailySalesRow row = byDay.get(day);
            if (row != null) {
                revenue = revenue.add(row.revenue());
                orders += row.orderCount();
            }
        }
        return new Window(orders, revenue);
    }

    private BigDecimal divide(BigDecimal value, int denominator) {
        return value.divide(
            BigDecimal.valueOf(Math.max(1, denominator)),
            6,
            RoundingMode.HALF_UP
        );
    }

    private record Window(long orders, BigDecimal revenue) {}

    public record SalesForecast(
        String dataQuality,
        String method,
        int sampleDays,
        long paidOrdersInSample,
        BigDecimal actualRevenue7d,
        BigDecimal actualRevenueSample,
        BigDecimal forecastRevenue7d,
        BigDecimal forecastRevenue30d,
        BigDecimal forecastOrders7d,
        String note
    ) {
        static SalesForecast insufficient(String note) {
            return new SalesForecast(
                "INSUFFICIENT",
                "weighted_moving_average_7_30",
                0,
                0,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null,
                null,
                null,
                note
            );
        }
    }

    public record DemandForecast(
        String skuCode,
        String productName,
        String dataQuality,
        int sampleDays,
        BigDecimal units7d,
        BigDecimal units30d,
        BigDecimal stockQuantity,
        BigDecimal forecastUnits7d,
        BigDecimal expectedDailyUnits,
        BigDecimal stockCoverDays,
        String stockRisk
    ) {}
}
