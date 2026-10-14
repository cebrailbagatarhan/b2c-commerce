package com.harf29.commerce.fulfilment;

import static com.harf29.commerce.orderops.OperationInput.*;
import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.staff.StaffPrincipal;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FulfilmentService {
    static final String ELIGIBLE = "o.status='PAID' and o.fulfilment_status in ('UNFULFILLED','PREPARING')";
    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    public FulfilmentService(JdbcTemplate jdbc, StaffAuditRepository audit) { this.jdbc = jdbc; this.audit = audit; }

    @Transactional(readOnly = true)
    public Queue queue(String status, String assignee, String q, int page, long staffId) {
        String s = Objects.toString(status, "");
        if (!s.isEmpty() && !Set.of("BEKLIYOR", "TOPLANIYOR", "TOPLANDI", "PAKETLENDI").contains(s)) throw bad("Durum geçersiz.");
        String a = Objects.toString(assignee, "");
        if (!Set.of("", "ME", "UNASSIGNED").contains(a)) throw bad("Sorumlu filtresi geçersiz.");
        String text = text(q, 120, false);
        if (page < 0 || page > 100000) throw bad("Sayfa geçersiz.");
        String where = """
            from commerce_orders o left join fulfilment_tasks t on t.order_id=o.id left join staff_accounts sa on sa.id=t.assignee_staff_id
            where\s""" + ELIGIBLE + """
             and (?='' or coalesce(t.status,'BEKLIYOR')=?)
             and (?='' or position(lower(?) in lower(o.order_key))>0)
             and (?='' or (?='ME' and t.assignee_staff_id=?) or (?='UNASSIGNED' and t.assignee_staff_id is null))
            """;
        Object[] args = {s, s, text, text, a, a, staffId, a};
        long total = jdbc.queryForObject("select count(*) " + where, Long.class, args);
        var params = new ArrayList<>(Arrays.asList(args));
        params.add((long) page * 25);
        var items = jdbc.query("""
            select o.order_key, coalesce(t.status,'BEKLIYOR'), t.assignee_staff_id, sa.email, coalesce(t.version,0), o.paid_at,
              (select count(*) from commerce_order_lines l where l.order_id=o.id),
              (select coalesce(sum(l.quantity),0) from commerce_order_lines l where l.order_id=o.id),
              (select coalesce(sum(x.quantity),0) from fulfilment_scans x where x.order_id=o.id and x.voided_at is null)
            """ + where + " order by o.paid_at nulls last, o.id limit 25 offset ?",
            (rs, n) -> new QueueRow(rs.getString(1), rs.getString(2), rs.getObject(3, Long.class), rs.getString(4), rs.getInt(5),
                rs.getObject(6, OffsetDateTime.class), rs.getInt(7), rs.getBigDecimal(8), rs.getBigDecimal(9)), params.toArray());
        return new Queue(items, total, page, 25);
    }

    @Transactional(readOnly = true)
    public TaskView get(String orderKey) {
        var o = order(orderKey, false);
        return view(o);
    }

    @Transactional
    public TaskView claim(String orderKey, StaffPrincipal staff, Integer version) {
        var o = order(orderKey, true);
        requireEligible(o);
        ensureTask(o.id());
        var t = task(o.id());
        if ("TOPLANIYOR".equals(t.status()) && Objects.equals(t.assignee(), staff.staffId())) return view(o);
        checkVersion(t, version);
        if (!"BEKLIYOR".equals(t.status())) throw conflict("Sipariş başka bir personelde veya toplama aşamasını geçmiş.");
        jdbc.update("update fulfilment_tasks set status='TOPLANIYOR',assignee_staff_id=?,claimed_at=now(),version=version+1,updated_at=now() where order_id=?", staff.staffId(), o.id());
        audit.record(staff.staffId(), "FULFILMENT_CLAIMED", "ORDER", orderKey, Map.of("version", t.version() + 1));
        return view(o);
    }

    @Transactional
    public TaskView release(String orderKey, StaffPrincipal staff, Integer version) {
        var o = order(orderKey, true);
        ensureTask(o.id());
        var t = task(o.id());
        if ("BEKLIYOR".equals(t.status())) return view(o);
        if ("PAKETLENDI".equals(t.status())) throw conflict("Paketlenmiş sipariş bırakılamaz.");
        boolean supervisor = staff.roles().contains("ADMIN") || staff.roles().contains("MANAGEMENT");
        if (!supervisor && !Objects.equals(t.assignee(), staff.staffId())) throw conflict("Siparişi yalnız sorumlusu bırakabilir.");
        checkVersion(t, version);
        jdbc.update("update fulfilment_tasks set status='BEKLIYOR',assignee_staff_id=null,version=version+1,updated_at=now() where order_id=?", o.id());
        audit.record(staff.staffId(), "FULFILMENT_RELEASED", "ORDER", orderKey, Map.of("version", t.version() + 1, "previousAssignee", Objects.toString(t.assignee(), "")));
        return view(o);
    }

    @Transactional
    public ScanResult scan(String orderKey, long staffId, ScanInput in) {
        if (in == null) throw bad("Okutma bilgisi gerekli.");
        String requestKey = key(in.requestKey());
        String code = text(in.code(), 96, true);
        BigDecimal qty = in.quantity() == null ? BigDecimal.ONE : in.quantity();
        if (qty.signum() <= 0 || qty.stripTrailingZeros().scale() > 3 || qty.compareTo(new BigDecimal("99999")) > 0) throw bad("Adet geçersiz.");
        var o = order(orderKey, true);
        var prior = jdbc.query("select scanned_code,quantity,staff_id,line_no from fulfilment_scans where order_id=? and request_key=?",
            (rs, n) -> new Object[]{rs.getString(1), rs.getBigDecimal(2), rs.getLong(3), rs.getInt(4)}, o.id(), requestKey);
        if (!prior.isEmpty()) {
            var p = prior.getFirst();
            if (!p[0].equals(code) || ((BigDecimal) p[1]).compareTo(qty) != 0 || (Long) p[2] != staffId) throw conflict("Bu istek anahtarı farklı bir okutma için kullanılmış.");
            return new ScanResult(view(o), lineInfo(o.id(), (Integer) p[3]), true);
        }
        requireEligible(o);
        ensureTask(o.id());
        var t = task(o.id());
        if (!"TOPLANIYOR".equals(t.status()) || !Objects.equals(t.assignee(), staffId)) throw conflict("Okutma için siparişi önce üzerinize almalısınız.");
        var lines = jdbc.query("""
            select l.line_no from commerce_order_lines l join catalog_skus s on s.id=l.sku_id
            where l.order_id=? and (lower(l.sku_code)=lower(?) or s.barcode=?) order by l.line_no
            """, (rs, n) -> rs.getInt(1), o.id(), code, code);
        if (lines.isEmpty()) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Yanlış ürün: okutulan kod bu siparişte yok.");
        int lineNo = lines.getFirst();
        var info = lineInfo(o.id(), lineNo);
        if (info.picked().add(qty).compareTo(info.quantity()) > 0)
            throw conflict("Fazla toplama: " + info.productName() + " için en fazla " + info.quantity().subtract(info.picked()).stripTrailingZeros().toPlainString() + " adet kaldı.");
        jdbc.update("insert into fulfilment_scans(order_id,line_no,request_key,staff_id,scanned_code,quantity) values(?,?,?,?,?,?)", o.id(), lineNo, requestKey, staffId, code, qty);
        return new ScanResult(view(o), lineInfo(o.id(), lineNo), false);
    }

    @Transactional
    public TaskView voidScan(String orderKey, long staffId, long scanId) {
        var o = order(orderKey, true);
        requireEligible(o);
        ensureTask(o.id());
        var t = task(o.id());
        if (!"TOPLANIYOR".equals(t.status()) || !Objects.equals(t.assignee(), staffId)) throw conflict("Okutma yalnız toplama sırasında sorumlusu tarafından geri alınabilir.");
        int n = jdbc.update("update fulfilment_scans set voided_at=now() where id=? and order_id=? and voided_at is null", scanId, o.id());
        if (n == 0) throw missing();
        audit.record(staffId, "FULFILMENT_SCAN_VOIDED", "ORDER", orderKey, Map.of("scanId", scanId));
        return view(o);
    }

    @Transactional
    public TaskView completePick(String orderKey, long staffId, Integer version) {
        var o = order(orderKey, true);
        ensureTask(o.id());
        var t = task(o.id());
        if (Objects.equals(t.assignee(), staffId) && Set.of("TOPLANDI", "PAKETLENDI").contains(t.status())) return view(o);
        requireEligible(o);
        requireAssignee(t, staffId, "TOPLANIYOR");
        checkVersion(t, version);
        var open = view(o).lines().stream().filter(l -> l.picked().compareTo(l.quantity()) < 0).count();
        if (open > 0) throw conflict("Toplama tamamlanamaz: " + open + " satırda eksik ürün var.");
        jdbc.update("update fulfilment_tasks set status='TOPLANDI',picked_at=now(),version=version+1,updated_at=now() where order_id=?", o.id());
        audit.record(staffId, "FULFILMENT_PICK_COMPLETED", "ORDER", orderKey, Map.of("version", t.version() + 1));
        return view(o);
    }

    @Transactional
    public TaskView pack(String orderKey, long staffId, Integer version) {
        var o = order(orderKey, true);
        ensureTask(o.id());
        var t = task(o.id());
        if (Objects.equals(t.assignee(), staffId) && "PAKETLENDI".equals(t.status())) return view(o);
        requireEligible(o);
        requireAssignee(t, staffId, "TOPLANDI");
        checkVersion(t, version);
        jdbc.update("update fulfilment_tasks set status='PAKETLENDI',packed_at=now(),version=version+1,updated_at=now() where order_id=?", o.id());
        audit.record(staffId, "FULFILMENT_PACKED", "ORDER", orderKey, Map.of("version", t.version() + 1));
        return view(o);
    }

    // ---- helpers ----
    private void requireAssignee(Task t, long staffId, String expected) {
        if (!expected.equals(t.status())) throw conflict("Bu geçiş mevcut durumda yapılamaz. Sayfayı yenileyin.");
        if (!Objects.equals(t.assignee(), staffId)) throw conflict("Sipariş başka bir personelde.");
    }
    private void checkVersion(Task t, Integer version) {
        if (version == null || version < 0) throw bad("Kayıt sürümü gerekli.");
        if (t.version() != version) throw conflict("Kayıt başka bir işlemle güncellendi. Sayfayı yenileyin.");
    }
    private void requireEligible(Ord o) {
        if (!"PAID".equals(o.status()) || !Set.of("UNFULFILLED", "PREPARING").contains(o.fulfilment()))
            throw conflict("Sipariş toplama için uygun değil (ödenmemiş, iptal edilmiş veya sevk edilmiş).");
    }
    private Ord order(String key, boolean lock) {
        return jdbc.query("select id,status,fulfilment_status from commerce_orders o where order_key=?" + (lock ? " for update" : ""),
            (rs, n) -> new Ord(rs.getLong(1), rs.getString(2), rs.getString(3), key), key).stream().findFirst().orElseThrow(() -> missing());
    }
    private void ensureTask(long orderId) { jdbc.update("insert into fulfilment_tasks(order_id) values(?) on conflict do nothing", orderId); }
    private Task task(long orderId) {
        return jdbc.queryForObject("select status,assignee_staff_id,version from fulfilment_tasks where order_id=?",
            (rs, n) -> new Task(rs.getString(1), rs.getObject(2, Long.class), rs.getInt(3)), orderId);
    }
    private LineView lineInfo(long orderId, int lineNo) {
        return lines(orderId).stream().filter(l -> l.lineNo() == lineNo).findFirst().orElseThrow(() -> missing());
    }
    private List<LineView> lines(long orderId) {
        return jdbc.query("""
            select l.line_no,l.sku_code,l.product_name,s.barcode,l.quantity,
              coalesce((select sum(x.quantity) from fulfilment_scans x where x.order_id=l.order_id and x.line_no=l.line_no and x.voided_at is null),0)
            from commerce_order_lines l join catalog_skus s on s.id=l.sku_id where l.order_id=? order by l.line_no
            """, (rs, n) -> new LineView(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6)), orderId);
    }
    private TaskView view(Ord o) {
        var t = jdbc.query("""
            select t.status,t.assignee_staff_id,sa.email,t.version,t.claimed_at,t.picked_at,t.packed_at
            from fulfilment_tasks t left join staff_accounts sa on sa.id=t.assignee_staff_id where t.order_id=?
            """, (rs, n) -> new State(rs.getString(1), rs.getObject(2, Long.class), rs.getString(3), rs.getInt(4),
                rs.getObject(5, OffsetDateTime.class), rs.getObject(6, OffsetDateTime.class), rs.getObject(7, OffsetDateTime.class)), o.id())
            .stream().findFirst().orElse(new State("BEKLIYOR", null, null, 0, null, null, null));
        var scans = jdbc.query("""
            select x.id,x.line_no,l.sku_code,x.quantity,sa.email,x.created_at,x.voided_at
            from fulfilment_scans x join commerce_order_lines l on l.order_id=x.order_id and l.line_no=x.line_no
            left join staff_accounts sa on sa.id=x.staff_id where x.order_id=? order by x.id desc limit 50
            """, (rs, n) -> new ScanRow(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getBigDecimal(4), rs.getString(5),
                rs.getObject(6, OffsetDateTime.class), rs.getObject(7, OffsetDateTime.class) != null), o.id());
        boolean eligible = "PAID".equals(o.status()) && Set.of("UNFULFILLED", "PREPARING").contains(o.fulfilment());
        return new TaskView(o.key(), o.status(), o.fulfilment(), eligible, t, lines(o.id()), scans,
            "PAKETLENDI".equals(t.status()) ? "/siparisler/" + o.key() : null);
    }

    private record Ord(long id, String status, String fulfilment, String key) {}
    private record Task(String status, Long assignee, int version) {}
    public record State(String status, Long assigneeStaffId, String assigneeEmail, int version, OffsetDateTime claimedAt, OffsetDateTime pickedAt, OffsetDateTime packedAt) {}
    public record LineView(int lineNo, String skuCode, String productName, String barcode, BigDecimal quantity, BigDecimal picked) {}
    public record ScanRow(long id, int lineNo, String skuCode, BigDecimal quantity, String staffEmail, OffsetDateTime createdAt, boolean voided) {}
    public record TaskView(String orderKey, String orderStatus, String orderFulfilmentStatus, boolean eligible, State task, List<LineView> lines, List<ScanRow> scans, String shipmentHref) {}
    public record ScanResult(TaskView view, LineView line, boolean replay) {}
    public record ScanInput(String requestKey, String code, BigDecimal quantity) {}
    public record VersionInput(Integer version) {}
    public record QueueRow(String orderKey, String taskStatus, Long assigneeStaffId, String assigneeEmail, int version, OffsetDateTime paidAt, int lineCount, BigDecimal unitCount, BigDecimal pickedUnits) {}
    public record Queue(List<QueueRow> items, long total, int page, int size) {}
}
