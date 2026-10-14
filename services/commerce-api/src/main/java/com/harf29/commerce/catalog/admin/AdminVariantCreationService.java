package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.cache.CatalogCacheInvalidationCoordinator;
import com.harf29.commerce.search.SearchIndexOutboxRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminVariantCreationService {
    private final JdbcTemplate jdbc;
    private final AdminVariantService variants;
    private final SearchIndexOutboxRepository search;
    private final CatalogCacheInvalidationCoordinator cache;
    private final StaffAuditRepository audit;
    public AdminVariantCreationService(JdbcTemplate jdbc, AdminVariantService variants, SearchIndexOutboxRepository search,
        CatalogCacheInvalidationCoordinator cache, StaffAuditRepository audit) {
        this.jdbc=jdbc; this.variants=variants; this.search=search; this.cache=cache; this.audit=audit;
    }
    public record Option(long id,long attributeId,String attributeCode,String attributeName,String optionCode,String optionLabel) {}
    public record OptionInput(String attributeCode,String attributeName,String optionCode,String optionLabel) {}
    public record Create(List<Long> optionIds,String skuCode,String barcode,BigDecimal publicPrice,
        BigDecimal stockQuantity,BigDecimal vatRate,Boolean active,
        String saleUnit,BigDecimal packageQuantity) {
        /** Pre-unit-policy shape: a single ADET unit. */
        public Create(List<Long> optionIds,String skuCode,String barcode,BigDecimal publicPrice,
            BigDecimal stockQuantity,BigDecimal vatRate,Boolean active) {
            this(optionIds,skuCode,barcode,publicPrice,stockQuantity,vatRate,active,null,null);
        }
    }

    private void manual(long productId) {
        String source=jdbc.query("select source_kind from catalog_products where id=? for update",(rs,n)->rs.getString(1),productId)
            .stream().findFirst().orElseThrow(()->error(HttpStatus.NOT_FOUND,"Ürün bulunamadı."));
        if(!"ADMIN".equals(source)) throw error(HttpStatus.CONFLICT,"Netsis ürününe panelden varyant eklenemez.");
    }
    @Transactional(readOnly=true)
    public List<Option> options(String q) {
        if(q==null||q.length()>100) throw error(HttpStatus.BAD_REQUEST,"Seçenek araması en fazla 100 karakter olmalı.");
        String term="%"+q.trim().replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        return jdbc.query("""
            select o.id,a.id attribute_id,a.code attribute_code,a.name attribute_name,o.code,o.label
            from catalog_attributes a join catalog_attribute_options o on o.attribute_id=a.id
            where a.data_type='OPTION' and (a.name ilike ? escape '!' or o.label ilike ? escape '!')
            order by a.name,a.id,o.sort_order,o.id limit 200
            """,(rs,n)->new Option(rs.getLong("id"),rs.getLong("attribute_id"),rs.getString("attribute_code"),
                rs.getString("attribute_name"),rs.getString("code"),rs.getString("label")),term,term);
    }
    @Transactional
    public Option addOption(long staffId,long productId,OptionInput input) {
        manual(productId);
        String ac=code(input.attributeCode()),oc=code(input.optionCode());
        String an=label(input.attributeName()),ol=label(input.optionLabel());
        jdbc.update("insert into catalog_attributes(code,name,data_type) values (?,?,'OPTION') on conflict(code) do nothing",ac,an);
        var attribute=jdbc.queryForMap("select id,name,data_type from catalog_attributes where code=? for update",ac);
        if(!an.equals(attribute.get("name"))||!"OPTION".equals(attribute.get("data_type")))
            throw error(HttpStatus.CONFLICT,"Özellik kodu farklı bir tanıma ait. Mevcut tanımı kullanın veya başka kod seçin.");
        long aid=((Number)attribute.get("id")).longValue();
        jdbc.update("insert into catalog_attribute_options(attribute_id,code,label) values (?,?,?) on conflict(attribute_id,code) do nothing",aid,oc,ol);
        var option=jdbc.queryForMap("select id,label from catalog_attribute_options where attribute_id=? and code=?",aid,oc);
        if(!ol.equals(option.get("label"))) throw error(HttpStatus.CONFLICT,"Seçenek kodu farklı bir etikete ait.");
        long id=((Number)option.get("id")).longValue();
        audit.record(staffId,"CATALOG_OPTION_DEFINE","CATALOG_OPTION",String.valueOf(id),Map.of("productId",productId));
        return new Option(id,aid,ac,an,oc,ol);
    }
    @Transactional
    public AdminVariantService.Variant create(long staffId,long productId,Create input) {
        manual(productId);
        if(input==null||input.optionIds()==null||input.optionIds().isEmpty()||input.optionIds().size()>6
            ||input.optionIds().stream().anyMatch(id->id==null||id<1)||new HashSet<>(input.optionIds()).size()!=input.optionIds().size()
            ||input.active()==null) throw error(HttpStatus.BAD_REQUEST,"Bir ile altı farklı özellik seçeneği ve aktiflik bilgisi gerekiyor.");
        String sku=AdminCatalogService.validSku(input.skuCode()),barcode=AdminCatalogService.validBarcode(input.barcode());
        BigDecimal price=input.publicPrice()==null?null:AdminVariantService.decimal(input.publicPrice(),2,new BigDecimal("999999999999.99"),"Fiyat");
        BigDecimal stock=AdminVariantService.decimal(input.stockQuantity(),3,new BigDecimal("99999999999.999"),"Stok");
        BigDecimal vat=AdminVariantService.decimal(input.vatRate(),2,new BigDecimal("100"),"KDV");
        SaleUnit unit=input.saleUnit()==null?SaleUnit.ADET:SaleUnit.parse(input.saleUnit());
        BigDecimal packageQuantity=unit.packageQuantity(input.packageQuantity());
        BarcodePackageGuard.check(jdbc,barcode,unit,packageQuantity,0);
        // The ERP free-text unit column is informational only for manual rows; sale_unit is the policy.
        List<String> legacyUnits=jdbc.query("select distinct unit from catalog_skus where product_id=?",(rs,n)->rs.getString(1),productId);
        String legacyUnit=legacyUnits.size()==1?legacyUnits.getFirst():"AD";
        String marks=String.join(",",Collections.nCopies(input.optionIds().size(),"?"));
        var opts=jdbc.query("select o.id,o.attribute_id from catalog_attribute_options o join catalog_attributes a on a.id=o.attribute_id where a.data_type='OPTION' and o.id in ("+marks+") order by o.attribute_id",
            (rs,n)->new long[]{rs.getLong(1),rs.getLong(2)},input.optionIds().toArray());
        if(opts.size()!=input.optionIds().size()||opts.stream().map(o->o[1]).distinct().count()!=opts.size())
            throw error(HttpStatus.BAD_REQUEST,"Her özellikten yalnız bir geçerli seçenek seçin.");
        List<Object> duplicateArgs=new ArrayList<>();duplicateArgs.add(productId);duplicateArgs.add(opts.size());duplicateArgs.addAll(input.optionIds());duplicateArgs.add(opts.size());
        Long duplicate=jdbc.queryForObject("select count(*) from catalog_skus s where s.product_id=? and (select count(*) from catalog_sku_option_values v where v.sku_id=s.id)=? and (select count(*) from catalog_sku_option_values v where v.sku_id=s.id and v.option_id in ("+marks+"))=?",Long.class,duplicateArgs.toArray());
        if(duplicate!=null&&duplicate>0) throw error(HttpStatus.CONFLICT,"Bu seçenek kombinasyonu zaten var; pasif kayıtları da kontrol edin.");
        String key="options:"+opts.stream().map(o->o[1]+"="+o[0]).collect(Collectors.joining(","));
        Long id=jdbc.queryForObject("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,public_price,stock_quantity,vat_rate,is_active,source_kind,sale_unit,package_quantity)
            values (?,?,?,?,?,?,?,?,?,?,'ADMIN',?,?) returning id
            """,Long.class,productId,"ADMIN-SKU-"+UUID.randomUUID(),sku,key,barcode,legacyUnit,price,stock,vat,input.active(),unit.name(),packageQuantity);
        for(var option:opts) jdbc.update("insert into catalog_sku_option_values(sku_id,attribute_id,option_id) values (?,?,?)",id,option[1],option[0]);
        jdbc.update("update catalog_products set updated_at=now() where id=?",productId);
        search.enqueue(productId);cache.invalidateAfterCommit();
        audit.record(staffId,"CATALOG_VARIANT_CREATE","CATALOG_SKU",String.valueOf(id),Map.of("productId",productId,"saleUnit",unit.name(),"packageQuantity",packageQuantity.toPlainString()));
        return variants.detail(productId,id);
    }
    private static String code(String s) {
        if(s==null||!s.matches("[a-z0-9][a-z0-9-]{0,95}"))throw error(HttpStatus.BAD_REQUEST,"Kod küçük harf, rakam ve tireyle en fazla 96 karakter olmalı.");return s;
    }
    private static String label(String s) {
        if(s==null||s.isBlank()||s.trim().length()>180||s.chars().anyMatch(Character::isISOControl))throw error(HttpStatus.BAD_REQUEST,"Özellik ve seçenek adı 1–180 görünür karakter olmalı.");return s.trim();
    }
    private static ResponseStatusException error(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}
