package com.harf29.commerce.catalog.admin;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import com.harf29.commerce.staff.StaffAuditRepository;

@Service
public class AdminCatalogImportService {
    /** Most data rows one reviewed import may carry; the whole file is still applied in a single transaction. */
    public static final int MAX_ROWS = 1000;
    /** Serialized size ceiling of the rows (the admin UI limits the file to 2 MB; descriptions expand in JSON). */
    static final int MAX_JSON_CHARS = 4_000_000;
    private final JdbcTemplate jdbc;
    private final AdminCatalogService catalog;
    private final AdminVariantService variants;
    private final ObjectMapper json;
    private final StaffAuditRepository audit;
    public AdminCatalogImportService(JdbcTemplate jdbc,AdminCatalogService catalog,AdminVariantService variants,ObjectMapper json,StaffAuditRepository audit) {
        this.jdbc=jdbc;this.catalog=catalog;this.variants=variants;this.json=json;this.audit=audit;
    }
    public record Row(String skuCode,String barcode,String publicPrice,String stockQuantity,String vatRate,
        String name,String slug,String categorySlug,String brandName,String description,
        String saleUnit,String packageQuantity) {
        /** Pre-unit shape (10 columns): unit and package quantity stay blank (= keep existing / ADET,1 for new). */
        public Row(String skuCode,String barcode,String publicPrice,String stockQuantity,String vatRate,
            String name,String slug,String categorySlug,String brandName,String description) {
            this(skuCode,barcode,publicPrice,stockQuantity,vatRate,name,slug,categorySlug,brandName,description,null,null);
        }
    }
    public record Line(int row,String action,Row input,Long productId,Long skuId,Long version,
        Map<String,String> before,Map<String,String> after,List<String> errors) {}
    public record Preview(UUID id,List<Line> lines,boolean valid,String status) {}

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Preview preview(long staffId,List<Row> rows) {
        if(rows==null||rows.isEmpty()||rows.size()>MAX_ROWS)throw bad("Dosya 1–"+MAX_ROWS+" ürün satırı içermeli.");
        if(json.writeValueAsString(rows).length()>MAX_JSON_CHARS)throw bad("İçe aktarma verisi çok büyük.");
        // Unapplied previews are never reused after expiry; keep their (large) plans from piling up. Applied ones stay as the idempotency record.
        jdbc.update("delete from catalog_import_previews where status='PREVIEW' and expires_at<now()-interval '1 day'");
        Set<String> codes=new HashSet<>(),barcodes=new HashSet<>(),slugs=new HashSet<>();
        List<Line> lines=new ArrayList<>();
        for(int n=0;n<rows.size();n++) {
            Row row=rows.get(n);Line line=check(n+2,row);
            List<String> errors=new ArrayList<>(line.errors());
            if(row!=null) {
                String code=clean(row.skuCode());if(!codes.add(code))errors.add("Dosyada aynı SKU birden fazla satırda var.");
                String barcode=clean(row.barcode());if(!barcode.isBlank()&&!barcodes.add(barcode))errors.add("Dosyada mükerrer barkod var.");
                if("CREATE".equals(line.action())&&!slugs.add(clean(row.slug()).toLowerCase(Locale.ROOT)))errors.add("Dosyada mükerrer ürün adresi var.");
            }
            lines.add(new Line(line.row(),line.action(),row,line.productId(),line.skuId(),line.version(),line.before(),line.after(),List.copyOf(errors)));
        }
        UUID id=UUID.randomUUID();
        jdbc.update("insert into catalog_import_previews(id,staff_id,plan) values (?,?,?::jsonb)",id,staffId,json.writeValueAsString(lines));
        return new Preview(id,lines,lines.stream().allMatch(l->l.errors().isEmpty()),"PREVIEW");
    }
    @Transactional
    public Preview apply(long staffId,UUID id) {
        var stored=jdbc.queryForList("select plan::text,status,expires_at>now() valid from catalog_import_previews where id=? and staff_id=? for update",id,staffId);
        if(stored.isEmpty())throw error(HttpStatus.NOT_FOUND,"Aktarım önizlemesi bulunamadı.");
        var saved=stored.getFirst();
        List<Line> lines=Arrays.asList(json.readValue((String)saved.get("plan"),Line[].class));
        if("APPLIED".equals(saved.get("status")))return new Preview(id,lines,true,"APPLIED");
        if(!Boolean.TRUE.equals(saved.get("valid")))throw conflict("Önizlemenin süresi doldu; dosyayı tekrar kontrol edin.");
        if(lines.stream().anyMatch(l->!l.errors().isEmpty()))throw conflict("Hatalı satırlar düzeltilmeden aktarım uygulanamaz.");
        // Lock all existing products in a stable order before locking their SKUs.
        lines.stream().filter(l->l.productId()!=null).map(Line::productId).distinct().sorted().forEach(pid->
            jdbc.queryForList("select id from catalog_products where id=? for update",pid));
        lines.stream().filter(l->l.skuId()!=null).map(Line::skuId).distinct().sorted().forEach(sid->
            jdbc.queryForList("select id from catalog_skus where id=? for update",sid));
        for(Line line:lines) {
            Line current=check(line.row(),line.input());
            if(!current.errors().isEmpty()||!Objects.equals(line.skuId(),current.skuId())||!Objects.equals(line.version(),current.version())||!line.action().equals(current.action()))
                throw conflict("Satır "+line.row()+" önizlemeden sonra değişti; hiçbir satır uygulanmadı. Yeni önizleme hazırlayın.");
        }
        for(Line line:lines) {
            Row row=line.input();
            if("CREATE".equals(line.action())) {
                Unit unit=resolveUnit(row,null,null);
                catalog.create(staffId,productInput(row),unit.unit(),unit.quantity());
            }
            else {
                var existing=variants.detail(line.productId(),line.skuId());
                variants.update(staffId,line.productId(),line.skuId(),new AdminVariantService.Edit(line.version(),row.skuCode(),row.barcode(),number(row.publicPrice(),2,"Fiyat"),number(row.stockQuantity(),3,"Stok"),number(row.vatRate(),2,"KDV"),existing.active(),
                    blank(row.saleUnit())?null:row.saleUnit().trim(),blank(row.packageQuantity())?null:number(row.packageQuantity(),3,"Paket adedi")));
            }
        }
        jdbc.update("update catalog_import_previews set status='APPLIED',applied_at=now() where id=?",id);
        audit.record(staffId,"CATALOG_IMPORT_APPLY","CATALOG_IMPORT",id.toString(),Map.of("rows",lines.size()));
        return new Preview(id,lines,true,"APPLIED");
    }
    private Line check(int n,Row row) {
        Long pid=null,sid=null,version=null;String action="CREATE";Map<String,String> before=Map.of(),after=Map.of();List<String> errors=new ArrayList<>();
        try {
            if(row==null)throw bad("Boş satır.");
            String code=AdminCatalogService.validSku(row.skuCode()),barcode=AdminCatalogService.validBarcode(row.barcode());
            BigDecimal price=AdminVariantService.decimal(number(row.publicPrice(),2,"Fiyat"),2,new BigDecimal("999999999999.99"),"Fiyat");
            BigDecimal stock=AdminVariantService.decimal(number(row.stockQuantity(),3,"Stok"),3,new BigDecimal("99999999999.999"),"Stok");
            BigDecimal vat=AdminVariantService.decimal(number(row.vatRate(),2,"KDV"),2,new BigDecimal("100"),"KDV");
            Unit unit=null;
            after=values(barcode,price,stock,vat,null); // shown even when a later check rejects the row
            var matches=jdbc.queryForList("select s.id,s.product_id,p.source_kind,p.name,p.slug from catalog_skus s join catalog_products p on p.id=s.product_id where s.sku_code=?",code);
            if(!matches.isEmpty()) {
                var match=matches.getFirst();pid=((Number)match.get("product_id")).longValue();sid=((Number)match.get("id")).longValue();action="UPDATE";
                var variant=variants.detail(pid,sid);version=variant.version();before=values(variant.barcode(),variant.publicPrice(),variant.stockQuantity(),variant.vatRate(),new Unit(SaleUnit.parse(variant.saleUnit()),variant.packageQuantity()));
                unit=resolveUnit(row,variant.saleUnit(),variant.packageQuantity());
                if(!"ADMIN".equals(match.get("source_kind"))||!"ADMIN".equals(variant.sourceKind()))throw bad("Netsis kaynaklı kayıt güncellenemez.");
                if((!clean(row.name()).isEmpty()&&!clean(row.name()).equals(match.get("name")))||(!clean(row.slug()).isEmpty()&&!clean(row.slug()).equals(match.get("slug"))))
                    throw bad("Mevcut SKU aktarımı yalnız barkod/fiyat/stok/KDV değiştirir; ürün adı ve adresi eşleşmeli veya boş olmalı.");
                if(!clean(row.categorySlug()).isEmpty()||!clean(row.brandName()).isEmpty()||!clean(row.description()).isEmpty())
                    throw bad("Mevcut SKU için kategori, marka ve açıklama hücrelerini boş bırakın; bunlar yalnız yeni ürün içindir.");
            } else {
                unit=resolveUnit(row,null,null);
                catalog.validate(productInput(row),true);
                if(jdbc.queryForObject("select count(*) from catalog_categories where slug=? and is_active=true",Integer.class,row.categorySlug())!=1)throw bad("Aktif kategori bulunamadı.");
                if(jdbc.queryForObject("select count(*) from catalog_products where slug=?",Integer.class,clean(row.slug()).toLowerCase(Locale.ROOT))>0)throw bad("Ürün adresi zaten var; yeni varyant için varyant ekranını kullanın.");
                if(clean(row.description()).length()>10000)throw bad("Açıklama en fazla 10000 karakter olmalı.");
            }
            after=values(barcode,price,stock,vat,unit);
            BarcodePackageGuard.check(jdbc,barcode,unit.unit(),unit.quantity(),sid==null?0L:sid);
            if(barcode!=null&&jdbc.queryForObject("select count(*) from catalog_skus where barcode=? and id<>?",Integer.class,barcode,sid==null?-1L:sid)>0)throw bad("Barkod başka SKU kaydında kullanılıyor.");
        } catch(ResponseStatusException e) {errors.add(e.getReason()==null?"Geçersiz satır.":e.getReason());}
        return new Line(n,action,row,pid,sid,version,before,after,errors);
    }
    private AdminCatalogService.ProductInput productInput(Row r) {
        return new AdminCatalogService.ProductInput(r.name(),r.slug(),r.description(),r.brandName(),r.categorySlug(),r.skuCode(),r.barcode(),number(r.publicPrice(),2,"Fiyat"),number(r.stockQuantity(),3,"Stok"),number(r.vatRate(),2,"KDV"),false);
    }
    private static BigDecimal number(String s,int scale,String field) {
        if(s==null||!s.trim().matches("[0-9]+([.,][0-9]{1,"+scale+"})?"))throw bad(field+" geçerli bir pozitif/sıfır sayı olmalı; binlik ayırıcı kullanmayın.");
        return new BigDecimal(s.trim().replace(',','.'));
    }
    private record Unit(SaleUnit unit,BigDecimal quantity) {}
    /**
     * Same rules as the variant editor: blank = keep the existing unit/quantity (ADET,1 for a new SKU);
     * switching to a package unit needs an explicit quantity; only KUTU/PAKET/KOLI may exceed 1.
     */
    private static Unit resolveUnit(Row row,String currentUnit,BigDecimal currentQuantity) {
        SaleUnit current=currentUnit==null?SaleUnit.ADET:SaleUnit.parse(currentUnit);
        SaleUnit unit=blank(row.saleUnit())?current:SaleUnit.parse(row.saleUnit());
        BigDecimal given=blank(row.packageQuantity())?null:number(row.packageQuantity(),3,"Paket adedi");
        boolean changed=currentUnit==null?!blank(row.saleUnit())&&unit!=SaleUnit.ADET:unit!=current;
        if(changed&&unit.packaged()&&given==null)throw bad("Paket birimine geçerken paket adedini de girin.");
        BigDecimal quantity=given==null&&!changed&&currentQuantity!=null?currentQuantity.setScale(3):unit.packageQuantity(given);
        return new Unit(unit,quantity);
    }
    private static boolean blank(String s){return s==null||s.isBlank();}
    private static Map<String,String> values(String barcode,BigDecimal price,BigDecimal stock,BigDecimal vat,Unit unit) {
        Map<String,String> map=new LinkedHashMap<>();
        map.put("barcode",barcode==null?"":barcode);map.put("publicPrice",price==null?"":price.toPlainString());
        map.put("stockQuantity",stock.toPlainString());map.put("vatRate",vat.toPlainString());
        if(unit!=null){map.put("saleUnit",unit.unit().name());map.put("packageQuantity",unit.quantity().toPlainString());}
        return Collections.unmodifiableMap(map);
    }
    private static String clean(String s){return s==null?"":s.trim();}
    private static ResponseStatusException bad(String s){return error(HttpStatus.BAD_REQUEST,s);}
    private static ResponseStatusException conflict(String s){return error(HttpStatus.CONFLICT,s);}
    private static ResponseStatusException error(HttpStatus status,String s){return new ResponseStatusException(status,s);}
}
