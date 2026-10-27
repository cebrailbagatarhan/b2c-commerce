package com.harf29.commerce.orderops;

import static com.harf29.commerce.orderops.OperationInput.*;
import com.harf29.commerce.orderhistory.OrderHistoryService;
import com.harf29.commerce.returns.ReturnService;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class OrderOperationsService {
    private final JdbcTemplate jdbc;
    private final OrderHistoryService history;
    private final ReturnService returns;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;
    public OrderOperationsService(JdbcTemplate jdbc,OrderHistoryService history,ReturnService returns,StaffAuditRepository audit,ObjectMapper json) {
        this.jdbc=jdbc;this.history=history;this.returns=returns;this.audit=audit;this.json=json;
    }
    @Transactional(readOnly=true)
    public Page search(String query,String status,LocalDate from,LocalDate to,int page) {
        String q=text(query,120,false);String filter=Objects.toString(status,"");
        if(!filter.isEmpty() && !Set.of("AWAITING_PAYMENT","PAID","EXPIRED","CANCELLED","PAYMENT_REVIEW").contains(filter)) throw bad("Sipariş durumu geçersiz.");
        if(page<0 || page>100000 || from!=null && to!=null && from.isAfter(to)) throw bad("Sayfa veya tarih aralığı geçersiz.");
        OffsetDateTime start=from==null?OffsetDateTime.parse("1900-01-01T00:00:00Z"):from.atStartOfDay(ZoneId.of("Europe/Istanbul")).toOffsetDateTime();
        OffsetDateTime end=to==null?OffsetDateTime.parse("9999-12-31T00:00:00Z"):to.plusDays(1).atStartOfDay(ZoneId.of("Europe/Istanbul")).toOffsetDateTime();
        String where="""
            from commerce_orders o join customer_accounts a on a.id=o.account_id
            left join order_operations op on op.order_id=o.id left join staff_accounts sa on sa.id=op.assigned_staff_id
            where (?='' or position(lower(?) in lower(o.order_key))>0 or position(lower(?) in lower(a.email))>0)
            and (?='' or o.status=?) and o.created_at>=? and o.created_at<?
            """;
        Object[] args={q,q,q,filter,filter,start,end};
        long total=jdbc.queryForObject("select count(*) "+where,Long.class,args);
        var parameters=new ArrayList<Object>(Arrays.asList(args));parameters.add((long)page*25);
        var items=jdbc.query("select o.order_key,a.email,o.status,o.fulfilment_status,o.grand_total,o.created_at,sa.email,coalesce(op.version,0) "+where+" order by o.id desc limit 25 offset ?",
            (rs,n)->new Row(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getBigDecimal(5),rs.getObject(6,OffsetDateTime.class),rs.getString(7),rs.getInt(8)),parameters.toArray());
        return new Page(items,total,page,25);
    }
    private Order order(String orderKey,boolean lock) {
        return jdbc.query("select id,account_id from commerce_orders where order_key=?"+(lock?" for update":""),(rs,n)->new Order(rs.getLong(1),rs.getLong(2)),orderKey)
            .stream().findFirst().orElseThrow(()->missing());
    }
    @Transactional(readOnly=true)
    public Detail get(String orderKey) {
        var order=order(orderKey,false);
        var customer=jdbc.queryForObject("select email from customer_accounts where id=?",String.class,order.accountId());
        var addresses=jdbc.queryForObject("select shipping_address_snapshot::text,billing_address_snapshot::text from commerce_orders where id=?",
            (rs,n)->new Addresses(json.readTree(rs.getString(1)),json.readTree(rs.getString(2))),order.id());
        var operations=jdbc.query("""
            select op.assigned_staff_id,s.email,op.version from order_operations op left join staff_accounts s on s.id=op.assigned_staff_id where op.order_id=?
            """,(rs,n)->new Assignment(rs.getObject(1,Long.class),rs.getString(2),rs.getInt(3)),order.id()).stream().findFirst().orElse(new Assignment(null,null,0));
        var notes=jdbc.query("""
            select n.id,s.email,n.body,n.created_at from order_internal_notes n left join staff_accounts s on s.id=n.staff_id where n.order_id=? order by n.id desc
            """,(rs,n)->new Note(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getObject(4,OffsetDateTime.class)),order.id());
        var payments=jdbc.query("select status,amount,currency,created_at from payment_attempts where order_id=? order by id desc",
            (rs,n)->new Payment(rs.getString(1),rs.getBigDecimal(2),rs.getString(3),rs.getObject(4,OffsetDateTime.class)),order.id());
        return new Detail(customer,history.get(order.accountId(),orderKey),addresses,operations,notes,payments,returns.contextForOrder(order.id()));
    }
    @Transactional
    public Note note(String orderKey,long staffId,NoteInput input) {
        if(input==null) throw bad("Not gerekli.");
        String body=text(input.body(),2000,true);String requestKey=key(input.requestKey());
        var order=order(orderKey,true);
        var existing=jdbc.query("select id,body,staff_id from order_internal_notes where order_id=? and request_key=?",(rs,n)->new ExistingNote(rs.getLong(1),rs.getString(2),rs.getObject(3,Long.class)),order.id(),requestKey);
        if(!existing.isEmpty()) {
            var old=existing.getFirst();
            if(!old.body().equals(body) || !Objects.equals(old.staffId(),staffId)) throw conflict("Bu istek anahtarı farklı bir not için kullanılmış.");
            return get(orderKey).notes().stream().filter(n->n.id()==old.id()).findFirst().orElseThrow();
        }
        Long id=jdbc.queryForObject("insert into order_internal_notes(order_id,staff_id,request_key,body) values(?,?,?,?) returning id",Long.class,order.id(),staffId,requestKey,body);
        audit.record(staffId,"ORDER_NOTE_ADDED","ORDER",orderKey,Map.of("noteId",id));
        return get(orderKey).notes().stream().filter(n->n.id()==id).findFirst().orElseThrow();
    }
    @Transactional
    public Assignment assign(String orderKey,long staffId,AssignmentInput input) {
        if(input==null || input.version()==null || input.version()<0 || input.claim()==null) throw bad("Sorumlu işlem bilgisi gerekli.");
        var order=order(orderKey,true);
        jdbc.update("insert into order_operations(order_id) values(?) on conflict do nothing",order.id());
        Assignment old=jdbc.queryForObject("select assigned_staff_id,version from order_operations where order_id=?",(rs,n)->new Assignment(rs.getObject(1,Long.class),null,rs.getInt(2)),order.id());
        if(old.version()!=input.version()) throw conflict("Sipariş sorumlusu değişti. Sayfayı yenileyin.");
        if(old.staffId()!=null && old.staffId()!=staffId) throw conflict("Sipariş başka bir personele atanmış. Önce mevcut sorumlu bırakmalı.");
        Long target=input.claim()?staffId:null;
        if(!Objects.equals(old.staffId(),target)) {
            jdbc.update("update order_operations set assigned_staff_id=?,version=version+1 where order_id=?",target,order.id());
            audit.record(staffId,input.claim()?"ORDER_CLAIMED":"ORDER_RELEASED","ORDER",orderKey,Map.of());
        }
        return get(orderKey).assignment();
    }
    private record Order(long id,long accountId) {}
    private record ExistingNote(long id,String body,Long staffId) {}
    public record Row(String orderKey,String email,String status,String fulfilmentStatus,BigDecimal grandTotal,OffsetDateTime createdAt,String assigneeEmail,int assignmentVersion) {}
    public record Page(List<Row> items,long total,int page,int size) {}
    public record Addresses(JsonNode shipping,JsonNode billing) {}
    public record Assignment(Long staffId,String email,int version) {}
    public record Note(long id,String staffEmail,String body,OffsetDateTime createdAt) {}
    public record Payment(String status,BigDecimal amount,String currency,OffsetDateTime createdAt) {}
    public record Detail(String customerEmail,OrderHistoryService.OrderDetail detail,Addresses addresses,Assignment assignment,List<Note> notes,List<Payment> payments,ReturnService.Context returns) {}
    public record NoteInput(String requestKey,String body) {}
    public record AssignmentInput(Integer version,Boolean claim) {}
}
