package com.harf29.commerce.fulfilment;

import static com.harf29.commerce.orderops.OperationInput.*;
import com.harf29.commerce.returns.ReturnService;
import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.staff.StaffPrincipal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Not transactional itself: every item runs in its own transaction and reports its own result. */
@Service
public class BulkOperationsService {
    public static final int MAX_BATCH = 100;
    static final int EXPORT_LIMIT = 5000;
    private static final Logger log = LoggerFactory.getLogger(BulkOperationsService.class);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final StaffAuditRepository audit;
    private final ReturnService returns;
    public BulkOperationsService(JdbcTemplate jdbc, PlatformTransactionManager tm, StaffAuditRepository audit, ReturnService returns) {
        this.jdbc = jdbc; this.tx = new TransactionTemplate(tm); this.audit = audit; this.returns = returns;
    }

    public Response assign(StaffPrincipal staff, AssignInput in) {
        var items = validate(in == null ? null : in.items());
        Long target = in.staffId();
        if (target != null) {
            Integer ok = jdbc.queryForObject("""
                select count(*) from staff_accounts a where a.id=? and a.status='ACTIVE'
                and exists(select 1 from staff_account_roles r where r.staff_account_id=a.id and r.role in ('ADMIN','MANAGEMENT','SUPPORT','WAREHOUSE'))
                """, Integer.class, target);
            if (ok == null || ok == 0) throw bad("Seçilen personel atanabilir değil.");
        }
        boolean supervisor = staff.roles().contains("ADMIN") || staff.roles().contains("MANAGEMENT");
        return run(items, item -> {
            Long orderId = jdbc.query("select id from commerce_orders where order_key=? for update", (rs, n) -> rs.getLong(1), item.key()).stream().findFirst().orElseThrow(() -> missing());
            jdbc.update("insert into order_operations(order_id) values(?) on conflict do nothing", orderId);
            var cur = jdbc.queryForObject("select assigned_staff_id,version from order_operations where order_id=?",
                (rs, n) -> new Object[]{rs.getObject(1, Long.class), rs.getInt(2)}, orderId);
            if (item.version() == null || item.version() < 0) throw bad("Kayıt sürümü gerekli.");
            if ((Integer) cur[1] != item.version()) throw conflict("Sorumlu değişti. Listeyi yenileyin.");
            Long previous = (Long) cur[0];
            if (Objects.equals(previous, target)) return;
            if (previous != null && !supervisor && previous != staff.staffId()) throw conflict("Sipariş başka bir personele atanmış.");
            jdbc.update("update order_operations set assigned_staff_id=?,version=version+1 where order_id=?", target, orderId);
            audit.record(staff.staffId(), "ORDER_ASSIGNED_BULK", "ORDER", item.key(),
                Map.of("to", Objects.toString(target, ""), "from", Objects.toString(previous, ""), "version", item.version() + 1));
        });
    }

    public Response receiveReturns(StaffPrincipal staff, List<Item> raw) {
        var items = validate(raw);
        // ReturnService.transition is its own transaction and writes the RETURN_RECEIVED audit event per item.
        return run(items, item -> returns.transition(item.key(), new ReturnService.Transition(item.version(), "RECEIVED", ""), staff.staffId()));
    }

    private Response run(List<Item> items, java.util.function.Consumer<Item> work) {
        var results = new ArrayList<Result>();
        for (Item item : items) {
            try {
                tx.executeWithoutResult(s -> work.accept(item));
                results.add(new Result(item.key(), true, null));
            } catch (ResponseStatusException e) {
                results.add(new Result(item.key(), false, e.getReason() == null ? "İşlem yapılamadı." : e.getReason()));
            } catch (RuntimeException e) {
                log.warn("Bulk item failed: {}", e.getClass().getSimpleName());
                results.add(new Result(item.key(), false, "Beklenmeyen hata."));
            }
        }
        int ok = (int) results.stream().filter(Result::ok).count();
        return new Response(ok, results.size() - ok, results);
    }

    private List<Item> validate(List<Item> items) {
        if (items == null || items.isEmpty()) throw bad("En az bir kayıt seçin.");
        if (items.size() > MAX_BATCH) throw bad("Tek seferde en fazla " + MAX_BATCH + " kayıt işlenebilir.");
        var seen = new HashSet<String>();
        for (Item i : items) {
            if (i == null || i.key() == null || i.key().isBlank() || i.key().length() > 64) throw bad("Kayıt anahtarı geçersiz.");
            if (!seen.add(i.key())) throw bad("Aynı kayıt birden fazla seçilmiş.");
        }
        return items;
    }

    public Export export(StaffPrincipal staff, String query, String status, LocalDate from, LocalDate to) {
        String q = text(query, 120, false);
        String filter = Objects.toString(status, "");
        if (!filter.isEmpty() && !Set.of("AWAITING_PAYMENT", "PAID", "EXPIRED", "CANCELLED", "PAYMENT_REVIEW").contains(filter)) throw bad("Sipariş durumu geçersiz.");
        if (from != null && to != null && from.isAfter(to)) throw bad("Tarih aralığı geçersiz.");
        var zone = ZoneId.of("Europe/Istanbul");
        OffsetDateTime start = from == null ? OffsetDateTime.parse("1900-01-01T00:00:00Z") : from.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime end = to == null ? OffsetDateTime.parse("9999-12-31T00:00:00Z") : to.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        var rows = jdbc.query("""
            select o.order_key,o.status,o.fulfilment_status,o.grand_total,o.currency,o.created_at,o.paid_at,sa.email
            from commerce_orders o join customer_accounts a on a.id=o.account_id
            left join order_operations op on op.order_id=o.id left join staff_accounts sa on sa.id=op.assigned_staff_id
            where (?='' or position(lower(?) in lower(o.order_key))>0 or position(lower(?) in lower(a.email))>0)
            and (?='' or o.status=?) and o.created_at>=? and o.created_at<? order by o.id desc limit ?
            """, (rs, n) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4).toPlainString(), rs.getString(5),
                Objects.toString(rs.getObject(6, OffsetDateTime.class).atZoneSameInstant(zone).toLocalDateTime(), ""),
                rs.getObject(7, OffsetDateTime.class) == null ? "" : rs.getObject(7, OffsetDateTime.class).atZoneSameInstant(zone).toLocalDateTime().toString(),
                Objects.toString(rs.getString(8), "")}, q, q, q, filter, filter, start, end, EXPORT_LIMIT + 1);
        boolean truncated = rows.size() > EXPORT_LIMIT;
        if (truncated) rows = rows.subList(0, EXPORT_LIMIT);
        var sb = new StringBuilder("﻿");
        sb.append(csv(new String[]{"Sipariş no", "Durum", "Gönderim durumu", "Genel toplam", "Para birimi", "Oluşturulma", "Ödeme zamanı", "Sorumlu"}));
        for (var r : rows) sb.append(csv(r));
        // Customer e-mail is intentionally not exported; the filter text is not logged because it may contain an e-mail address.
        audit.record(staff.staffId(), "ORDERS_EXPORTED", "ORDER_LIST", "csv",
            Map.of("count", rows.size(), "status", filter, "hasQuery", !q.isEmpty(), "truncated", truncated));
        return new Export(sb.toString().getBytes(StandardCharsets.UTF_8), rows.size(), truncated);
    }

    static String csv(String[] cells) {
        var sb = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) sb.append(';');
            String c = cells[i] == null ? "" : cells[i];
            if (!c.isEmpty() && "=+-@\t\r".indexOf(c.charAt(0)) >= 0) c = "'" + c; // spreadsheet formula injection guard
            if (c.contains(";") || c.contains("\"") || c.contains("\n") || c.contains("\r")) c = "\"" + c.replace("\"", "\"\"") + "\"";
            sb.append(c);
        }
        return sb.append("\r\n").toString();
    }

    public record Item(String key, Integer version) {}
    public record AssignInput(Long staffId, List<Item> items) {}
    public record ReceiveInput(List<Item> items) {}
    public record Result(String key, boolean ok, String reason) {}
    public record Response(int succeeded, int failed, List<Result> results) {}
    public record Export(byte[] body, int count, boolean truncated) {}
    public record StaffOption(long id, String email, String displayName) {}

    public List<StaffOption> assignable() {
        return jdbc.query("""
            select a.id,a.email,a.display_name from staff_accounts a where a.status='ACTIVE'
            and exists(select 1 from staff_account_roles r where r.staff_account_id=a.id and r.role in ('ADMIN','MANAGEMENT','SUPPORT','WAREHOUSE'))
            order by lower(coalesce(a.display_name,a.email)),a.id
            """, (rs, n) -> new StaffOption(rs.getLong(1), rs.getString(2), rs.getString(3)));
    }
}
