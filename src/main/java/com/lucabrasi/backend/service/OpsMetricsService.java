package com.lucabrasi.backend.service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Counts and totals for the Overview, Orders and Payments screens. Days are India time. */
@Service
public class OpsMetricsService {
    private final JdbcTemplate jdbc;

    public OpsMetricsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private long count(String where, Object... args) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM customer_orders WHERE " + where, Long.class, args);
        return n == null ? 0 : n;
    }

    private long rupees(String sql, Object... args) {
        Long paise = jdbc.queryForObject(sql, Long.class, args);
        return paise == null ? 0 : paise / 100;
    }

    private static Timestamp dayStart(LocalDate day) {
        return Timestamp.from(day.atStartOfDay(OrderService.INDIA).toInstant());
    }

    @Transactional(readOnly = true)
    public Map<String, Long> orderTabCounts() {
        Map<String, Long> c = new LinkedHashMap<>();
        c.put("ALL", count("1=1"));
        c.put("PENDING_ACCEPTANCE", count("acceptance_status='PENDING_ACCEPTANCE'"));
        c.put("PREPARING", count("acceptance_status='ACCEPTED' AND fulfillment_status IN ('CONFIRMED','QUALITY_CHECKED')"));
        c.put("PACKED", count("fulfillment_status='PACKED'"));
        c.put("UNASSIGNED", count("fulfillment_status='PACKED' AND assigned_delivery_partner_id IS NULL"));
        c.put("SHIPPED", count("fulfillment_status IN ('SHIPPED','IN_TRANSIT')"));
        c.put("DELIVERED", count("fulfillment_status='DELIVERED'"));
        c.put("CANCELLED", count("fulfillment_status='CANCELLED'"));
        c.put("EXCEPTIONS", count("fulfillment_status<>'CANCELLED' AND (delivery_status='FAILED_ATTEMPT' OR payment_status='FAILED' OR inventory_state='RECOVERY_REQUIRED')"));
        return c;
    }

    public record PaymentSummary(long collectedRupees, long collectedOrders, long pendingRupees, long pendingOrders,
                                 long refundsToReview, long refundsToReviewRupees, long cashHeldRupees, long cashHeldRiders,
                                 long shortCashOrders) { }

    @Transactional(readOnly = true)
    public PaymentSummary paymentSummary(LocalDate from, LocalDate to) {
        Timestamp start = from == null ? Timestamp.from(Instant.EPOCH) : dayStart(from);
        Timestamp end = to == null ? Timestamp.from(Instant.now().plus(Duration.ofDays(1))) : dayStart(to.plusDays(1));
        String range = " AND created_at >= ? AND created_at < ?";
        long collected = rupees("SELECT COALESCE(SUM(total_paise),0) FROM customer_orders WHERE payment_status='PAID'" + range, start, end);
        long collectedOrders = count("payment_status='PAID'" + range, start, end);
        long pending = rupees("SELECT COALESCE(SUM(total_paise),0) FROM customer_orders WHERE payment_status IN ('PENDING','FAILED') AND fulfillment_status<>'CANCELLED'" + range, start, end);
        long pendingOrders = count("payment_status IN ('PENDING','FAILED') AND fulfillment_status<>'CANCELLED'" + range, start, end);
        Long refunds = jdbc.queryForObject("SELECT COUNT(*) FROM refund_requests WHERE status IN ('REQUESTED','APPROVED','PICKUP_ASSIGNED')", Long.class);
        long refundRupees = rupees("SELECT COALESCE(SUM(approved_amount_paise),0) FROM refund_requests WHERE status IN ('REQUESTED','APPROVED','PICKUP_ASSIGNED')");
        Long cash = jdbc.queryForObject("SELECT COALESCE(SUM(cod_collected_rupees),0) FROM delivery_partners", Long.class);
        Long riders = jdbc.queryForObject("SELECT COUNT(*) FROM delivery_partners WHERE cod_collected_rupees > 0", Long.class);
        long shortCash = count("cod_collected_paise > 0 AND cod_collected_paise < total_paise" + range, start, end);
        return new PaymentSummary(collected, collectedOrders, pending, pendingOrders, refunds == null ? 0 : refunds,
                refundRupees, cash == null ? 0 : cash, riders == null ? 0 : riders, shortCash);
    }

    public record Overview(long revenueToday, long revenueYesterday, long ordersToday, long ordersYesterday,
                           Integer deliverySuccessPercent, long deliveredLast30, long failedLast30,
                           long delayedDispatches, long pinRules, long activeRiders, long activeHubs) { }

    @Transactional(readOnly = true)
    public Overview overview() {
        return overview(LocalDate.now(OrderService.INDIA));
    }

    /** Figures for one day compared with the day before. */
    @Transactional(readOnly = true)
    public Overview overview(LocalDate day) {
        LocalDate today = day == null ? LocalDate.now(OrderService.INDIA) : day;
        Timestamp t0 = dayStart(today), y0 = dayStart(today.minusDays(1)), t1 = dayStart(today.plusDays(1));
        long revToday = rupees("SELECT COALESCE(SUM(total_paise),0) FROM customer_orders WHERE payment_status='PAID' AND created_at>=? AND created_at<?", t0, t1);
        long revYesterday = rupees("SELECT COALESCE(SUM(total_paise),0) FROM customer_orders WHERE payment_status='PAID' AND created_at>=? AND created_at<?", y0, t0);
        long ordToday = count("created_at>=? AND created_at<?", t0, t1);
        long ordYesterday = count("created_at>=? AND created_at<?", y0, t0);
        Timestamp d30 = Timestamp.from(Instant.now().minus(Duration.ofDays(30)));
        long delivered = count("delivery_status='DELIVERED' AND delivered_at >= ?", d30);
        long failed = count("delivery_status='FAILED_ATTEMPT' AND updated_at >= ?", d30);
        Integer success = delivered + failed == 0 ? null : (int) Math.round(100.0 * delivered / (delivered + failed));
        Timestamp dayAgo = Timestamp.from(Instant.now().minus(Duration.ofHours(24)));
        long delayed = count("fulfillment_status IN ('PACKED','SHIPPED','IN_TRANSIT') AND updated_at < ?", dayAgo);
        long pinRules = 0;
        for (String rules : jdbc.queryForList("SELECT serviceable_pincodes FROM delivery_partners WHERE active=TRUE "
                + "UNION ALL SELECT serviceable_pincodes FROM brand_partners WHERE status='APPROVED'", String.class)) {
            if (rules != null) for (String r : rules.split("[,\\s]+")) if (!r.isBlank()) pinRules++;
        }
        Long riders = jdbc.queryForObject("SELECT COUNT(*) FROM delivery_partners WHERE active=TRUE", Long.class);
        Long hubs = jdbc.queryForObject("SELECT COUNT(*) FROM brand_partners WHERE status='APPROVED'", Long.class);
        return new Overview(revToday, revYesterday, ordToday, ordYesterday, success, delivered, failed, delayed, pinRules,
                riders == null ? 0 : riders, (hubs == null ? 0 : hubs) + 1);
    }
}
