package com.harf29.commerce.fulfilment;

import static com.harf29.commerce.orderops.OperationInput.*;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PickListService {
    static final int MAX_ORDERS = 100;
    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    public PickListService(JdbcTemplate jdbc, StaffAuditRepository audit) { this.jdbc = jdbc; this.audit = audit; }

    @Transactional
    public Created create(long staffId, CreateInput in) {
        if (in == null || in.orderKeys() == null || in.orderKeys().isEmpty()) throw bad("En az bir sipariş seçin.");
        if (in.orderKeys().size() > MAX_ORDERS) throw bad("En fazla " + MAX_ORDERS + " sipariş seçilebilir.");
        var keys = new LinkedHashSet<String>();
        for (String k : in.orderKeys()) keys.add(text(k, 64, true));
        var eligible = new ArrayList<Long>();
        var skipped = new ArrayList<Skipped>();
        for (String k : keys) {
            var row = jdbc.query("select id,status,fulfilment_status from commerce_orders where order_key=?",
                (rs, n) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getString(3)}, k).stream().findFirst();
            if (row.isEmpty()) skipped.add(new Skipped(k, "Sipariş bulunamadı."));
            else if (reason((String) row.get()[1], (String) row.get()[2]) != null) skipped.add(new Skipped(k, reason((String) row.get()[1], (String) row.get()[2])));
            else eligible.add((Long) row.get()[0]);
        }
        if (eligible.isEmpty()) throw bad("Seçilen siparişlerin hiçbiri toplama için uygun değil.");
        String listKey = "pl_" + UUID.randomUUID();
        Long id = jdbc.queryForObject("insert into fulfilment_pick_lists(list_key,created_by_staff_id) values(?,?) returning id", Long.class, listKey, staffId);
        for (long orderId : eligible) jdbc.update("insert into fulfilment_pick_list_orders(pick_list_id,order_id) values(?,?)", id, orderId);
        audit.record(staffId, "PICK_LIST_CREATED", "PICK_LIST", listKey, Map.of("orderCount", eligible.size(), "skippedCount", skipped.size()));
        return new Created(listKey, eligible.size(), skipped);
    }

    @Transactional(readOnly = true)
    public List<ListRow> recent() {
        return jdbc.query("""
            select p.list_key,p.created_at,sa.email,(select count(*) from fulfilment_pick_list_orders x where x.pick_list_id=p.id)
            from fulfilment_pick_lists p left join staff_accounts sa on sa.id=p.created_by_staff_id order by p.id desc limit 25
            """, (rs, n) -> new ListRow(rs.getString(1), rs.getObject(2, OffsetDateTime.class), rs.getString(3), rs.getInt(4)));
    }

    @Transactional(readOnly = true)
    public PickList get(String listKey) {
        var head = jdbc.query("""
            select p.id,p.created_at,sa.email from fulfilment_pick_lists p left join staff_accounts sa on sa.id=p.created_by_staff_id where p.list_key=?
            """, (rs, n) -> new Object[]{rs.getLong(1), rs.getObject(2, OffsetDateTime.class), rs.getString(3)}, listKey).stream().findFirst().orElseThrow(() -> missing());
        long id = (Long) head[0];
        var orders = new ArrayList<OrderRow>();
        var dropped = new ArrayList<Skipped>();
        var members = jdbc.query("""
            select o.id,o.order_key,o.status,o.fulfilment_status,coalesce(t.status,'BEKLIYOR'),sa.email
            from fulfilment_pick_list_orders m join commerce_orders o on o.id=m.order_id
            left join fulfilment_tasks t on t.order_id=o.id left join staff_accounts sa on sa.id=t.assignee_staff_id
            where m.pick_list_id=? order by o.paid_at nulls last,o.id
            """, (rs, n) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)}, id);
        var totals = new TreeMap<String, Agg>();
        for (var m : members) {
            String why = reason((String) m[2], (String) m[3]);
            if (why != null) { dropped.add(new Skipped((String) m[1], why)); continue; }
            orders.add(new OrderRow((String) m[1], (String) m[4], (String) m[5]));
            var parts = jdbc.query("""
                select l.sku_code,l.product_name,s.barcode,l.quantity from commerce_order_lines l join catalog_skus s on s.id=l.sku_id where l.order_id=? order by l.line_no
                """, (rs, n) -> new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)}, (Long) m[0]);
            for (var p : parts) {
                var agg = totals.computeIfAbsent((String) p[0], k -> new Agg((String) p[1], (String) p[2]));
                agg.total = agg.total.add((BigDecimal) p[3]);
                agg.orders.add(new Part((String) m[1], (BigDecimal) p[3]));
            }
        }
        var lines = totals.entrySet().stream().map(e -> new Line(e.getKey(), e.getValue().name, e.getValue().barcode, e.getValue().total, e.getValue().orders)).toList();
        return new PickList(listKey, (OffsetDateTime) head[1], (String) head[2], orders, dropped, lines);
    }

    static String reason(String status, String fulfilment) {
        if ("CANCELLED".equals(status) || "CANCELLED".equals(fulfilment)) return "Sipariş iptal edilmiş.";
        if (!"PAID".equals(status)) return "Sipariş ödenmemiş.";
        if (!Set.of("UNFULFILLED", "PREPARING").contains(fulfilment)) return "Sipariş sevk edilmiş.";
        return null;
    }

    private static final class Agg {
        final String name; final String barcode; BigDecimal total = BigDecimal.ZERO; final List<Part> orders = new ArrayList<>();
        Agg(String name, String barcode) { this.name = name; this.barcode = barcode; }
    }
    public record CreateInput(List<String> orderKeys) {}
    public record Skipped(String orderKey, String reason) {}
    public record Created(String listKey, int orderCount, List<Skipped> skipped) {}
    public record ListRow(String listKey, OffsetDateTime createdAt, String createdByEmail, int orderCount) {}
    public record OrderRow(String orderKey, String taskStatus, String assigneeEmail) {}
    public record Part(String orderKey, BigDecimal quantity) {}
    public record Line(String skuCode, String productName, String barcode, BigDecimal totalQuantity, List<Part> orders) {}
    public record PickList(String listKey, OffsetDateTime createdAt, String createdByEmail, List<OrderRow> orders, List<Skipped> dropped, List<Line> lines) {}
}
