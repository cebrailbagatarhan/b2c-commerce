package com.harf29.commerce.staff;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StaffSessionRepository {
    private final JdbcTemplate jdbc;
    private final StaffRepository staff;

    public StaffSessionRepository(JdbcTemplate jdbc, StaffRepository staff) {
        this.jdbc = jdbc;
        this.staff = staff;
    }

    public void create(long staffId, String tokenHash, OffsetDateTime expiresAt) {
        jdbc.update("""
            insert into staff_sessions(staff_account_id, token_hash, expires_at)
            values (?, ?, ?)
            """, staffId, tokenHash, expiresAt);
    }

    public Optional<StaffPrincipal> authenticate(String tokenHash) {
        List<StaffPrincipal> rows = jdbc.query("""
            select a.id, a.email, a.must_change_password
            from staff_sessions s
            join staff_accounts a on a.id = s.staff_account_id
            where s.token_hash = ?
              and s.revoked_at is null
              and s.expires_at > now()
              and a.status = 'ACTIVE'
            """,
            (rs, rowNum) -> new StaffPrincipal(
                rs.getLong("id"),
                rs.getString("email"),
                staff.roles(rs.getLong("id")),
                rs.getBoolean("must_change_password")
            ),
            tokenHash
        );

        if (!rows.isEmpty()) {
            jdbc.update("""
                update staff_sessions
                set last_seen_at = now()
                where token_hash = ?
                  and last_seen_at < now() - interval '5 minutes'
                """, tokenHash);
        }
        return rows.stream().findFirst();
    }

    public void revoke(String tokenHash) {
        jdbc.update("""
            update staff_sessions
            set revoked_at = coalesce(revoked_at, now())
            where token_hash = ?
            """, tokenHash);
    }

    /** Revokes every live session of the account; returns the number of sessions revoked. */
    public int revokeAll(long staffId) {
        return jdbc.update("""
            update staff_sessions
            set revoked_at = now()
            where staff_account_id = ? and revoked_at is null
            """, staffId);
    }

    /** Revokes every live session of the account except the one with the given token hash. */
    public int revokeAllExcept(long staffId, String keepTokenHash) {
        return jdbc.update("""
            update staff_sessions
            set revoked_at = now()
            where staff_account_id = ? and revoked_at is null and token_hash <> ?
            """, staffId, keepTokenHash);
    }
}
