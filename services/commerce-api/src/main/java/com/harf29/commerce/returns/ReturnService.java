package com.harf29.commerce.returns;

import static com.harf29.commerce.orderops.OperationInput.*;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReturnService {
    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    public ReturnService(JdbcTemplate jdbc, StaffAuditRepository audit) { this.jdbc = jdbc; this.audit = audit; }

    private Order owned(long accountId, String key, boolean lock) {
        return jdbc.query("select id, status from commerce_orders where account_id=? and order_key=?" + (lock ? " for update" : ""),
            (rs,n) -> new Order(rs.getLong(1),rs.getString(2)), accountId,key).stream().findFirst().orElseThrow(() -> missing());
    }
    @Transactional(readOnly=true)
    public Context customer(long accountId, String orderKey) { return context(owned(accountId,orderKey,false)); }
    public Context contextForOrder(long orderId) {
        Order order = jdbc.query("select id,status from commerce_orders where id=?", (rs,n)->new Order(rs.getLong(1),rs.getString(2)),orderId)
            .stream().findFirst().orElseThrow(()->missing());
        return context(order);
    }
    private Context context(Order order) {
        boolean eligible = "PAID".equals(order.status());
        var lines = jdbc.query("""
            select l.line_no,l.product_name,l.sku_code,l.quantity,
                l.quantity - coalesce((select sum(rl.quantity) from return_request_lines rl
                    join return_requests r on r.id=rl.request_id
                    where rl.order_id=l.order_id and rl.line_no=l.line_no and r.status in ('SUBMITTED','APPROVED','RECEIVED')),0) as available
            from commerce_order_lines l where l.order_id=? order by l.line_no
            """, (rs,n)->new AvailableLine(rs.getInt(1),rs.getString(2),rs.getString(3),rs.getBigDecimal(4),rs.getBigDecimal(5)),order.id());
        var keys = jdbc.query("select return_key from return_requests where order_id=? order by id desc",(rs,n)->rs.getString(1),order.id());
        return new Context(eligible,false,eligible ? "Talebiniz incelenecek. Talep açılması para iadesi yapmaz." : "İade talebi yalnız ödenmiş sipariş için açılabilir.",lines,keys.stream().map(this::get).toList());
    }
    @Transactional
    public ReturnView create(long accountId,String orderKey,CreateInput input) {
        if(input==null) throw bad("İade bilgileri gerekli.");
        String requestKey=key(input.requestKey());
        if(!Set.of("DAMAGED","WRONG_ITEM","NOT_AS_EXPECTED","OTHER").contains(Objects.toString(input.reason(),""))) throw bad("İade nedeni seçin.");
        String comment=text(input.comment(),1000,false);
        if(input.lines()==null || input.lines().isEmpty() || input.lines().size()>100) throw bad("En az bir, en fazla 100 ürün satırı seçin.");
        var selected=new TreeMap<Integer,BigDecimal>();
        for(var line:input.lines()) {
            if(line==null || line.lineNo()<1 || line.quantity()==null || line.quantity().signum()<=0 || line.quantity().stripTrailingZeros().scale()>3 || line.quantity().compareTo(new BigDecimal("99999999999.999"))>0)
                throw bad("İade miktarı geçersiz.");
            if(selected.put(line.lineNo(),line.quantity().stripTrailingZeros())!=null) throw bad("Aynı ürün satırı tekrar seçilemez.");
        }
        String fingerprint=digest(input.reason()+"\n"+comment+"\n"+selected);
        Order order=owned(accountId,orderKey,true); // Serializes requests for the whole order, including quantity checks.
        var existing=jdbc.query("select return_key,fingerprint from return_requests where order_id=? and request_key=?",
            (rs,n)->new String[]{rs.getString(1),rs.getString(2)},order.id(),requestKey);
        if(!existing.isEmpty()) {
            if(!existing.getFirst()[1].equals(fingerprint)) throw conflict("Bu istek anahtarı farklı bir talep için kullanılmış.");
            return get(existing.getFirst()[0]);
        }
        if(!"PAID".equals(order.status())) throw conflict("Yalnız ödenmiş sipariş için iade talebi açılabilir.");
        var available=context(order).lines();
        for(var entry:selected.entrySet()) {
            var line=available.stream().filter(l->l.lineNo()==entry.getKey()).findFirst().orElseThrow(()->bad("Ürün bu siparişe ait değil."));
            if(entry.getValue().compareTo(line.availableQuantity())>0) throw conflict("Talep edilen miktar kalan iade miktarını aşıyor.");
        }
        String returnKey="ret_"+UUID.randomUUID();
        Long id=jdbc.queryForObject("""
            insert into return_requests(return_key,order_id,request_key,fingerprint,reason,customer_comment,status)
            values(?,?,?,?,?,?,'SUBMITTED') returning id
            """,Long.class,returnKey,order.id(),requestKey,fingerprint,input.reason(),comment);
        selected.forEach((lineNo,quantity)->jdbc.update("insert into return_request_lines(request_id,order_id,line_no,quantity) values(?,?,?,?)",id,order.id(),lineNo,quantity));
        event(id,"SUBMITTED","CUSTOMER","İade talebi alındı.");
        return get(returnKey);
    }
    @Transactional
    public ReturnView withdraw(long accountId,String orderKey,String returnKey,Integer version) {
        Order order=owned(accountId,orderKey,true);
        var row=state(returnKey);
        if(row.orderId()!=order.id()) throw missing();
        checkVersion(row,version);
        if(!"SUBMITTED".equals(row.status())) throw conflict("Yalnız inceleme bekleyen talep geri çekilebilir.");
        change(row,"WITHDRAWN","CUSTOMER","Talep müşteri tarafından geri çekildi.");
        return get(returnKey);
    }
    @Transactional
    public ReturnView transition(String returnKey,Transition input,long staffId) {
        if(input==null) throw bad("Durum bilgisi gerekli.");
        // Lock order before request everywhere to avoid lock-order inversion with customer creation.
        Long orderId=jdbc.query("select order_id from return_requests where return_key=?",(rs,n)->rs.getLong(1),returnKey).stream().findFirst().orElseThrow(()->missing());
        jdbc.queryForObject("select id from commerce_orders where id=? for update",Long.class,orderId);
        var row=state(returnKey);
        checkVersion(row,input.version());
        String target=Objects.toString(input.status(),"");
        boolean allowed="SUBMITTED".equals(row.status()) && Set.of("APPROVED","REJECTED").contains(target)
            || "APPROVED".equals(row.status()) && "RECEIVED".equals(target);
        if(!allowed) throw conflict("Bu durum geçişi yapılamaz. Sayfayı yenileyin.");
        String message=text(input.message(),1000,"REJECTED".equals(target));
        if(message.isEmpty()) message="APPROVED".equals(target) ? "İade talebi onaylandı." : "Talepteki ürünler teslim alındı. Para iadesi henüz yapılmadı.";
        change(row,target,"STAFF",message);
        audit.record(staffId,"RETURN_"+target,"RETURN",returnKey,Map.of("version",row.version()+1));
        return get(returnKey);
    }
    private State state(String key) {
        return jdbc.query("select id,order_id,status,version from return_requests where return_key=? for update",
            (rs,n)->new State(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getInt(4)),key).stream().findFirst().orElseThrow(()->missing());
    }
    private void checkVersion(State row,Integer version) {
        if(version==null || version<0) throw bad("Kayıt sürümü gerekli.");
        if(row.version()!=version) throw conflict("Talep başka bir işlemle güncellendi. Sayfayı yenileyin.");
    }
    private void change(State row,String status,String actor,String message) {
        jdbc.update("update return_requests set status=?,version=version+1,updated_at=now() where id=?",status,row.id());
        event(row.id(),status,actor,message);
        // No stock update or refund is performed, including on receipt.
    }
    private void event(long id,String status,String actor,String message) {
        jdbc.update("insert into return_request_events(request_id,status,actor_type,message) values(?,?,?,?)",id,status,actor,message);
    }
    @Transactional(readOnly=true)
    public ReturnView get(String returnKey) {
        return jdbc.query("""
            select r.*,o.order_key from return_requests r join commerce_orders o on o.id=r.order_id where r.return_key=?
            """,(rs,n)->{
                long id=rs.getLong("id"); String status=rs.getString("status");
                var lines=jdbc.query("""
                    select rl.line_no,l.product_name,l.sku_code,rl.quantity from return_request_lines rl
                    join commerce_order_lines l on l.order_id=rl.order_id and l.line_no=rl.line_no
                    where rl.request_id=? order by rl.line_no
                    """,(lr,k)->new RequestedLine(lr.getInt(1),lr.getString(2),lr.getString(3),lr.getBigDecimal(4)),id);
                var events=jdbc.query("select status,actor_type,message,created_at from return_request_events where request_id=? order by id",
                    (er,k)->new Event(er.getString(1),er.getString(2),er.getString(3),er.getObject(4,OffsetDateTime.class)),id);
                return new ReturnView(rs.getString("return_key"),rs.getString("order_key"),rs.getString("reason"),rs.getString("customer_comment"),status,rs.getInt("version"),
                    refundStatus(id,status),false,rs.getObject("created_at",OffsetDateTime.class),lines,events);
            },returnKey).stream().findFirst().orElseThrow(()->missing());
    }
    /** Customer-facing, provider-neutral refund state derived from payment_refunds. */
    private String refundStatus(long returnId,String status) {
        var counts=jdbc.queryForMap("""
            select count(*) filter (where status in ('REQUESTED','PENDING_APPROVAL','SUBMITTED')) as open_count,
                   count(*) filter (where status='SUCCEEDED') as done_count,
                   count(*) filter (where status='FAILED') as failed_count
            from payment_refunds where return_request_id=?
            """,returnId);
        if(((Number)counts.get("open_count")).longValue()>0) return "PROCESSING";
        if(((Number)counts.get("done_count")).longValue()>0) return "REFUNDED";
        if(((Number)counts.get("failed_count")).longValue()>0) return "PROCESSING";
        return "RECEIVED".equals(status)?"WAITING_PROVIDER":"NOT_STARTED";
    }
    @Transactional(readOnly=true)
    public Queue queue(String status,int page) {
        if(page<0 || page>100000) throw bad("Sayfa geçersiz.");
        String filter=Objects.toString(status,"");
        if(!filter.isEmpty() && !Set.of("SUBMITTED","APPROVED","REJECTED","RECEIVED","WITHDRAWN").contains(filter)) throw bad("Durum geçersiz.");
        long total=jdbc.queryForObject("select count(*) from return_requests where (?='' or status=?)",Long.class,filter,filter);
        var items=jdbc.query("""
            select r.return_key,o.order_key,r.status,r.reason,r.created_at,r.version from return_requests r join commerce_orders o on o.id=r.order_id
            where (?='' or r.status=?) order by r.id desc limit 25 offset ?
            """,(rs,n)->new QueueRow(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getObject(5,OffsetDateTime.class),rs.getInt(6)),filter,filter,(long)page*25);
        return new Queue(items,total,page,25);
    }
    private static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private record Order(long id,String status) {}
    private record State(long id,long orderId,String status,int version) {}
    public record LineInput(int lineNo,BigDecimal quantity) {}
    public record CreateInput(String requestKey,String reason,String comment,List<LineInput> lines) {}
    public record Transition(Integer version,String status,String message) {}
    public record AvailableLine(int lineNo,String productName,String skuCode,BigDecimal orderedQuantity,BigDecimal availableQuantity) {}
    public record RequestedLine(int lineNo,String productName,String skuCode,BigDecimal quantity) {}
    public record Event(String status,String actorType,String message,OffsetDateTime createdAt) {}
    public record ReturnView(String returnKey,String orderKey,String reason,String comment,String status,int version,String refundStatus,boolean refundEnabled,OffsetDateTime createdAt,List<RequestedLine> lines,List<Event> events) {}
    public record Context(boolean eligible,boolean refundEnabled,String message,List<AvailableLine> lines,List<ReturnView> requests) {}
    public record QueueRow(String returnKey,String orderKey,String status,String reason,OffsetDateTime createdAt,int version) {}
    public record Queue(List<QueueRow> items,long total,int page,int size) {}
}
