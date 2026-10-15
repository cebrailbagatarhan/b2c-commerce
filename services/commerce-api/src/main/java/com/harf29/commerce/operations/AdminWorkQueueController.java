package com.harf29.commerce.operations;

import com.harf29.commerce.staff.StaffPrincipal;
import com.harf29.commerce.catalog.admin.AdminCatalogService;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;

@RestController
public class AdminWorkQueueController {
    private final JdbcTemplate jdbc;
    private final AdminCatalogService catalog;
    public AdminWorkQueueController(JdbcTemplate jdbc,AdminCatalogService catalog){this.jdbc=jdbc;this.catalog=catalog;}
    public record Item(String label,String href) {}
    public record Group(String key,String title,String description,long count,String href,List<Item> items) {}
    public record Queue(OffsetDateTime computedAt,List<Group> groups) {}
    @GetMapping("/api/v1/admin/work-queue")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT','SUPPORT','WAREHOUSE')")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Queue queue(@AuthenticationPrincipal StaffPrincipal staff) {
        List<Group> groups=new ArrayList<>();
        if(allowed(staff,"CONTENT")) {
            var missing=catalog.search("","ALL","ALL","","MISSING_IMAGE",0,5);
            groups.add(new Group("photos","Fotoğrafı eksik ürünler","Taslaklar dahil tüm katalog. İlk 5 kayıt gösterilir.",missing.total(),"/urunler?quality=MISSING_IMAGE",
                missing.items().stream().map(p->new Item(p.name(),"/urunler?q="+java.net.URLEncoder.encode(p.slug(),java.nio.charset.StandardCharsets.UTF_8))).toList()));
            String where="from catalog_products p where p.is_active and not exists(select 1 from catalog_skus s where s.product_id=p.id and s.is_active and s.public_price is not null)";
            groups.add(new Group("prices","Satış fiyatı eksik ürünler","Aktif, fiyatlı bir varyantı olmayan ürünler. İlk 5 kayıt gösterilir.",count("select count(*) "+where),"/urunler",
                jdbc.query("select p.id,p.name "+where+" order by p.updated_at,p.id limit 5",(rs,n)->new Item(rs.getString("name"),"/urunler/"+rs.getLong("id")+"/varyantlar"))));
        }
        if(allowed(staff,"WAREHOUSE")) {
            String where="""
                from catalog_skus s join catalog_products p on p.id=s.product_id
                where s.is_active and p.is_active and p.publication_status='PUBLISHED' and p.published_at<=now()
                and s.stock_quantity-coalesce((select sum(r.quantity) from inventory_reservations r
                    where r.sku_id=s.id and r.status='HELD' and r.expires_at>now()),0)<=5
                """;
            groups.add(new Group("stock","Azalan veya tükenen stok","Aktif rezervasyonlar düşüldükten sonra 5 birim ve altındaki SKU’lar. İlk 5 kayıt gösterilir.",count("select count(*) "+where),"/stok-talep",
                jdbc.query("select s.sku_code,p.name "+where+" order by s.stock_quantity,s.id limit 5",(rs,n)->new Item(rs.getString("name")+" · "+rs.getString("sku_code"),"/stok-talep"))));
        }
        if(allowed(staff,"SUPPORT")) {
            String where="from commerce_orders where status='PAID' and fulfilment_status in ('UNFULFILLED','PREPARING')";
            groups.add(new Group("shipping","Gönderim bekleyen siparişler","Ödenmiş ve henüz gönderilmemiş siparişler. En eski 5 kayıt gösterilir.",count("select count(*) "+where),"/siparisler",
                jdbc.query("select order_key "+where+" order by created_at,id limit 5",(rs,n)->new Item(rs.getString(1),"/siparisler/"+rs.getString(1)))));
            groups.add(new Group("returns","İnceleme bekleyen iadeler","Yeni gelen iade talepleri.",count("select count(*) from return_requests where status='SUBMITTED'"),"/iadeler",List.of()));
        }
        if(staff.roles().stream().anyMatch(r->r.equals("ADMIN")||r.equals("MANAGEMENT"))) {
            String where="from approval_requests where status='PENDING' and expires_at>now()";
            groups.add(new Group("approvals","Onay bekleyenler","İkinci kişinin onayını bekleyen iade ve personel işlemleri. En eski 5 kayıt gösterilir.",count("select count(*) "+where),"/onaylar",
                jdbc.query("select type,amount,currency "+where+" order by requested_at,id limit 5",(rs,n)->new Item(approvalLabel(rs.getString("type"))+(rs.getBigDecimal("amount")==null?"":" · "+rs.getBigDecimal("amount").toPlainString()+" "+rs.getString("currency")),"/onaylar"))));
        }
        return new Queue(OffsetDateTime.now(),List.copyOf(groups));
    }
    private static String approvalLabel(String type){return switch(type){case "REFUND"->"Para iadesi";case "STAFF_PASSWORD_RESET"->"Personel parola sıfırlama";case "STAFF_ROLE_ESCALATION"->"Personel rol yükseltme";case "STAFF_TWO_FACTOR_RESET"->"Personel 2FA sıfırlama";default->type;};}
    private boolean allowed(StaffPrincipal staff,String role){return staff.roles().stream().anyMatch(r->r.equals("ADMIN")||r.equals("MANAGEMENT")||r.equals(role));}
    private long count(String sql){return jdbc.queryForObject(sql,Long.class);}
}
