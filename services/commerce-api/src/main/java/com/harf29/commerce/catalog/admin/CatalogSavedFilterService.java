package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.staff.StaffPrincipal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Named filter sets for the catalog lists (V41). Personal by default: a staff member sees and changes only
 * their own. An ADMIN may share a filter with every catalog staff member; shared filters can be changed or
 * deleted only by an ADMIN. The stored value is exactly the filter the product and SKU lists accept
 * (q, source, publication, category, quality), validated through the same code that applies it.
 * Every create, change and delete is written to the staff audit trail.
 */
@Service
public class CatalogSavedFilterService {
    static final int MAX_PER_STAFF = 50;
    static final int MAX_SHARED = 100;
    private static final List<String> KEYS = List.of("q", "source", "publication", "category", "quality");

    private final JdbcTemplate jdbc;
    private final AdminCatalogService catalog;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;

    public CatalogSavedFilterService(JdbcTemplate jdbc, AdminCatalogService catalog, StaffAuditRepository audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.audit = audit;
        this.json = json;
    }

    private static final String SELECT = """
        select f.id, f.name, f.shared, f.owner_staff_id, f.filters::text as filters, f.version, f.created_at, f.updated_at,
               coalesce(nullif(trim(s.display_name), ''), s.email) as owner_label
        from catalog_saved_filters f
        join staff_accounts s on s.id = f.owner_staff_id
        """;

    /** Own filters first, then filters shared by others. */
    public List<SavedFilter> list(StaffPrincipal staff) {
        return jdbc.query(SELECT + """
            where f.owner_staff_id = ? or f.shared
            order by (f.owner_staff_id = ?) desc, lower(f.name), f.id
            """, (rs, row) -> map(rs, staff), staff.staffId(), staff.staffId());
    }

    @Transactional
    public SavedFilter create(StaffPrincipal staff, String name, boolean shared, Map<String, String> filters) {
        String cleanName = name(name);
        Map<String, String> stored = normalize(filters);
        if (shared) requireAdmin(staff, "Filtreyi yalnız yönetici (ADMIN) herkesle paylaşabilir.");
        // Serialise per owner so the quota cannot be raced past.
        jdbc.queryForObject("select id from staff_accounts where id = ? for update", Long.class, staff.staffId());
        Integer own = jdbc.queryForObject("select count(*) from catalog_saved_filters where owner_staff_id = ?", Integer.class, staff.staffId());
        if (own != null && own >= MAX_PER_STAFF) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "En fazla " + MAX_PER_STAFF + " kayıtlı filtre tutulabilir. Kullanılmayanları silin.");
        }
        if (shared) {
            Integer sharedCount = jdbc.queryForObject("select count(*) from catalog_saved_filters where shared", Integer.class);
            if (sharedCount != null && sharedCount >= MAX_SHARED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Paylaşılan filtre sınırına ulaşıldı.");
            }
        }
        long id;
        try {
            Long created = jdbc.queryForObject("""
                insert into catalog_saved_filters(owner_staff_id, name, shared, filters)
                values (?, ?, ?, ?::jsonb) returning id
                """, Long.class, staff.staffId(), cleanName, shared, json.writeValueAsString(stored));
            id = created == null ? 0 : created;
        } catch (DuplicateKeyException exception) {
            throw duplicate();
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", cleanName);
        meta.put("shared", shared);
        meta.put("filters", stored);
        audit.record(staff.staffId(), "CATALOG_SAVED_FILTER_CREATE", "CATALOG_SAVED_FILTER", String.valueOf(id), meta);
        return find(id, staff);
    }

    @Transactional
    public SavedFilter update(StaffPrincipal staff, long id, long expectedVersion, String name, Boolean shared, Map<String, String> filters) {
        Stored current = lock(id, staff);
        if (current.version() != expectedVersion) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Filtre başka biri tarafından değiştirildi. Listeyi yenileyin.");
        }
        requireModifiable(staff, current);
        String newName = name == null ? current.name() : name(name);
        boolean newShared = shared == null ? current.shared() : shared;
        if (newShared && !current.shared()) requireAdmin(staff, "Filtreyi yalnız yönetici (ADMIN) herkesle paylaşabilir.");
        Map<String, String> newFilters = filters == null ? current.filters() : normalize(filters);
        try {
            jdbc.update("""
                update catalog_saved_filters
                set name = ?, shared = ?, filters = ?::jsonb, version = version + 1, updated_at = now()
                where id = ?
                """, newName, newShared, json.writeValueAsString(newFilters), id);
        } catch (DuplicateKeyException exception) {
            throw duplicate();
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", newName);
        if (!newName.equals(current.name())) meta.put("previousName", current.name());
        meta.put("shared", newShared);
        meta.put("filters", newFilters);
        meta.put("ownerStaffId", current.ownerId());
        audit.record(staff.staffId(), "CATALOG_SAVED_FILTER_UPDATE", "CATALOG_SAVED_FILTER", String.valueOf(id), meta);
        return find(id, staff);
    }

    @Transactional
    public void delete(StaffPrincipal staff, long id) {
        Stored current = lock(id, staff);
        requireModifiable(staff, current);
        jdbc.update("delete from catalog_saved_filters where id = ?", id);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", current.name());
        meta.put("shared", current.shared());
        meta.put("ownerStaffId", current.ownerId());
        audit.record(staff.staffId(), "CATALOG_SAVED_FILTER_DELETE", "CATALOG_SAVED_FILTER", String.valueOf(id), meta);
    }

    // ---- helpers ---------------------------------------------------------------------------

    private SavedFilter find(long id, StaffPrincipal staff) {
        return jdbc.query(SELECT + " where f.id = ?", (rs, row) -> map(rs, staff), id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Filtre bulunamadı."));
    }

    /** Row lock; other people's private filters look non-existent. */
    private Stored lock(long id, StaffPrincipal staff) {
        Stored stored = jdbc.query("""
            select id, owner_staff_id, name, shared, filters::text as filters, version
            from catalog_saved_filters where id = ? for update
            """, (rs, row) -> new Stored(rs.getLong("id"), rs.getLong("owner_staff_id"), rs.getString("name"),
            rs.getBoolean("shared"), parse(rs.getString("filters")), rs.getLong("version")), id)
            .stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Filtre bulunamadı."));
        if (stored.ownerId() != staff.staffId() && !stored.shared()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Filtre bulunamadı.");
        }
        return stored;
    }

    private void requireModifiable(StaffPrincipal staff, Stored stored) {
        boolean admin = isAdmin(staff);
        boolean allowed = admin || (stored.ownerId() == staff.staffId() && !stored.shared());
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Paylaşılan filtreyi yalnız yönetici (ADMIN) değiştirebilir.");
        }
    }

    private static boolean isAdmin(StaffPrincipal staff) {
        return staff.roles().contains("ADMIN");
    }

    private static void requireAdmin(StaffPrincipal staff, String message) {
        if (!isAdmin(staff)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    private static String name(String raw) {
        String value = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (value.isEmpty() || value.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filtre adı 1–80 karakter olmalıdır.");
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filtre adı geçersiz karakter içeriyor.");
            }
        }
        return value;
    }

    private static ResponseStatusException duplicate() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Bu adla kayıtlı bir filtreniz zaten var.");
    }

    /** Only known keys; missing ones get the neutral default; the list code validates the values. */
    private Map<String, String> normalize(Map<String, String> input) {
        if (input != null) {
            for (String key : input.keySet()) {
                if (!KEYS.contains(key)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bilinmeyen filtre alanı: " + key);
            }
        }
        Map<String, String> stored = new LinkedHashMap<>();
        stored.put("q", value(input, "q", ""));
        stored.put("source", value(input, "source", "ALL"));
        stored.put("publication", value(input, "publication", "ALL"));
        stored.put("category", value(input, "category", ""));
        stored.put("quality", value(input, "quality", "ALL"));
        stored.put("q", stored.get("q").trim());
        // Throws 400 with the list's own message for an invalid value.
        catalog.buildFilter(stored.get("q"), stored.get("source"), stored.get("publication"), stored.get("category"), stored.get("quality"));
        return stored;
    }

    private static String value(Map<String, String> input, String key, String fallback) {
        String value = input == null ? null : input.get(key);
        return value == null ? fallback : value;
    }

    private Map<String, String> parse(String text) {
        return json.readValue(text, new TypeReference<LinkedHashMap<String, String>>() {});
    }

    private SavedFilter map(java.sql.ResultSet rs, StaffPrincipal staff) throws java.sql.SQLException {
        long owner = rs.getLong("owner_staff_id");
        boolean shared = rs.getBoolean("shared");
        return new SavedFilter(
            rs.getLong("id"), rs.getString("name"), shared, owner == staff.staffId(), rs.getString("owner_label"),
            parse(rs.getString("filters")), rs.getLong("version"),
            rs.getObject("updated_at", OffsetDateTime.class),
            isAdmin(staff) || (owner == staff.staffId() && !shared)
        );
    }

    private record Stored(long id, long ownerId, String name, boolean shared, Map<String, String> filters, long version) {}

    public record SavedFilter(
        long id, String name, boolean shared, boolean mine, String ownerLabel,
        Map<String, String> filters, long version, OffsetDateTime updatedAt, boolean editable
    ) {}
}
