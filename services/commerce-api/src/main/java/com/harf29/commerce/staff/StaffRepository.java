package com.harf29.commerce.staff;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StaffRepository {
    private final JdbcTemplate jdbc;

    public StaffRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long count() {
        Long value = jdbc.queryForObject("select count(*) from staff_accounts", Long.class);
        return value == null ? 0 : value;
    }

    public Optional<StaffAccount> findByNormalizedEmail(String email) {
        return jdbc.query("""
            select id, email, normalized_email, password_hash, status,
                   created_at, updated_at, display_name, must_change_password, version
            from staff_accounts
            where normalized_email = ?
            """, this::map, email).stream().findFirst();
    }

    public Optional<StaffAccount> findById(long id) {
        return jdbc.query("""
            select id, email, normalized_email, password_hash, status,
                   created_at, updated_at, display_name, must_change_password, version
            from staff_accounts
            where id = ?
            """, this::map, id).stream().findFirst();
    }

    public StaffAccount createAdmin(String email, String passwordHash) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash)
            values (?, ?, ?)
            returning id
            """, Long.class, email, normalize(email), passwordHash);
        ensureAdminRoles(id);
        return findById(id).orElseThrow();
    }

    public void updatePassword(long staffId, String passwordHash) {
        jdbc.update("""
            update staff_accounts
            set password_hash = ?, status = 'ACTIVE', updated_at = now()
            where id = ?
            """, passwordHash, staffId);
    }

    public void ensureAdminRoles(long staffId) {
        jdbc.update("""
            insert into staff_account_roles(staff_account_id, role)
            values (?, 'ADMIN'), (?, 'MANAGEMENT')
            on conflict do nothing
            """, staffId, staffId);
    }

    public void ensureFullAccessRoles(long staffId) {
        jdbc.update("""
            insert into staff_account_roles(staff_account_id, role)
            values
              (?, 'ADMIN'),
              (?, 'MANAGEMENT'),
              (?, 'SUPPORT'),
              (?, 'WAREHOUSE'),
              (?, 'CONTENT')
            on conflict do nothing
            """, staffId, staffId, staffId, staffId, staffId);
    }

    public Set<String> roles(long staffId) {
        List<String> rows = jdbc.queryForList("""
            select role
            from staff_account_roles
            where staff_account_id = ?
            order by role
            """, String.class, staffId);
        return new LinkedHashSet<>(rows);
    }

    public List<StaffAccount> list() {
        return jdbc.query("""
            select id, email, normalized_email, password_hash, status,
                   created_at, updated_at, display_name, must_change_password, version
            from staff_accounts
            order by created_at, id
            """, this::map);
    }


    // ---- staff management ------------------------------------------------

    public static final Set<String> ALL_ROLES =
        Set.of("ADMIN", "MANAGEMENT", "SUPPORT", "WAREHOUSE", "CONTENT");

    /**
     * Locks the target row and every account holding the ADMIN role (in id order, so concurrent
     * callers cannot deadlock). Callers must run inside a transaction; the last-admin guard is
     * evaluated only after this lock is held.
     */
    public void lockForAdminGuard(long targetId) {
        jdbc.queryForList("""
            select id from staff_accounts
            where id = ?
               or id in (select staff_account_id from staff_account_roles where role = 'ADMIN')
            order by id
            for update
            """, Long.class, targetId);
    }

    public long countActiveAdminsExcluding(long excludedId) {
        Long value = jdbc.queryForObject("""
            select count(*) from staff_accounts a
            where a.status = 'ACTIVE' and a.id <> ?
              and exists (select 1 from staff_account_roles r
                          where r.staff_account_id = a.id and r.role = 'ADMIN')
            """, Long.class, excludedId);
        return value == null ? 0 : value;
    }

    public long insert(String email, String displayName, String passwordHash, boolean mustChange) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, display_name,
                                       must_change_password)
            values (?, ?, ?, ?, ?)
            returning id
            """, Long.class, email, normalize(email), passwordHash, displayName, mustChange);
        return id;
    }

    public void replaceRoles(long staffId, Set<String> roles) {
        jdbc.update("delete from staff_account_roles where staff_account_id = ?", staffId);
        for (String role : roles) {
            jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", staffId, role);
        }
    }

    /** Returns true when the version matched and the row was updated. */
    public boolean updateProfile(long staffId, String displayName, long expectedVersion) {
        return jdbc.update("""
            update staff_accounts
            set display_name = ?, version = version + 1, updated_at = now()
            where id = ? and version = ?
            """, displayName, staffId, expectedVersion) == 1;
    }

    public void bumpVersion(long staffId) {
        jdbc.update("update staff_accounts set version = version + 1, updated_at = now() where id = ?", staffId);
    }

    public void setStatus(long staffId, String status) {
        jdbc.update("""
            update staff_accounts
            set status = ?, version = version + 1, updated_at = now()
            where id = ?
            """, status, staffId);
    }

    public void setPassword(long staffId, String passwordHash, boolean mustChange) {
        jdbc.update("""
            update staff_accounts
            set password_hash = ?, must_change_password = ?, version = version + 1, updated_at = now()
            where id = ?
            """, passwordHash, mustChange, staffId);
    }

    public Page search(String status, String role, String query, int page, int size) {
        StringBuilder where = new StringBuilder(" where 1=1");
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (status != null) { where.append(" and a.status = ?"); args.add(status); }
        if (role != null) {
            where.append(" and exists (select 1 from staff_account_roles r where r.staff_account_id = a.id and r.role = ?)");
            args.add(role);
        }
        if (query != null && !query.isBlank()) {
            where.append(" and (a.normalized_email like ? escape '\\' or lower(coalesce(a.display_name,'')) like ? escape '\\')");
            String like = "%" + escapeLike(query.trim().toLowerCase(java.util.Locale.ROOT)) + "%";
            args.add(like); args.add(like);
        }
        Long total = jdbc.queryForObject("select count(*) from staff_accounts a" + where, Long.class, args.toArray());
        java.util.List<Object> pageArgs = new java.util.ArrayList<>(args);
        pageArgs.add(size); pageArgs.add((long) page * size);
        List<StaffAccount> rows = jdbc.query("""
            select a.id, a.email, a.normalized_email, a.password_hash, a.status,
                   a.created_at, a.updated_at, a.display_name, a.must_change_password, a.version
            from staff_accounts a""" + where + " order by a.created_at, a.id limit ? offset ?",
            this::map, pageArgs.toArray());
        return new Page(rows, total == null ? 0 : total);
    }

    public static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public record Page(List<StaffAccount> rows, long total) {}

    private StaffAccount map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new StaffAccount(
            rs.getLong("id"),
            rs.getString("email"),
            rs.getString("normalized_email"),
            rs.getString("password_hash"),
            rs.getString("status"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class),
            rs.getString("display_name"),
            rs.getBoolean("must_change_password"),
            rs.getLong("version")
        );
    }

    public static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public record StaffAccount(
        long id,
        String email,
        String normalizedEmail,
        String passwordHash,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String displayName,
        boolean mustChangePassword,
        long version
    ) {}
}
