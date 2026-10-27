package com.harf29.commerce.staff;

import com.harf29.commerce.account.AccountValidation;
import com.harf29.commerce.approval.ApprovalProperties;
import com.harf29.commerce.approval.ApprovalService;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Staff account administration. Every mutation runs in one transaction that also writes the audit
 * event; audit metadata never contains passwords or hashes. The "at least one active ADMIN" and
 * self-protection guards are evaluated while holding row locks on all ADMIN accounts.
 */
@Service
public class StaffAdminService {
    private static final String TEMP_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StaffRepository staff;
    private final StaffSessionRepository sessions;
    private final StaffAuditRepository audit;
    private final PasswordEncoder passwords;
    private final ApprovalService approvals;
    private final ApprovalProperties approvalProperties;
    private final StaffTwoFactorService twoFactor;

    public StaffAdminService(
        StaffRepository staff,
        StaffSessionRepository sessions,
        StaffAuditRepository audit,
        PasswordEncoder passwords,
        ApprovalService approvals,
        ApprovalProperties approvalProperties,
        StaffTwoFactorService twoFactor
    ) {
        this.twoFactor = twoFactor;
        this.approvals = approvals;
        this.approvalProperties = approvalProperties;
        this.staff = staff;
        this.sessions = sessions;
        this.audit = audit;
        this.passwords = passwords;
    }

    @Transactional(readOnly = true)
    public PageResult<StaffView> list(String status, String role, String query, int page, int size) {
        String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (normalizedStatus != null && !Set.of("ACTIVE", "DISABLED").contains(normalizedStatus)) {
            throw bad("Geçersiz durum filtresi.");
        }
        String normalizedRole = role == null || role.isBlank() ? null : role.trim().toUpperCase(Locale.ROOT);
        if (normalizedRole != null && !StaffRepository.ALL_ROLES.contains(normalizedRole)) {
            throw bad("Geçersiz rol filtresi.");
        }
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        StaffRepository.Page result = staff.search(normalizedStatus, normalizedRole, query, safePage, safeSize);
        Set<Long> enabled = twoFactor.enabledAmong(result.rows().stream().map(StaffRepository.StaffAccount::id).toList());
        List<StaffView> items = result.rows().stream().map(row -> view(row, enabled.contains(row.id()))).toList();
        return new PageResult<>(items, safePage, safeSize, result.total());
    }

    @Transactional(readOnly = true)
    public StaffView get(long id) {
        return view(staff.findById(id).orElseThrow(StaffAdminService::notFound));
    }

    @Transactional
    public StaffView create(long actorId, CreateInput input) {
        if (input == null) throw bad("İstek gövdesi gerekli.");
        String email = normalizeEmail(input.email());
        String displayName = displayName(input.displayName());
        Set<String> roles = roles(input.roles());
        validatePassword(input.password());
        if (staff.findByNormalizedEmail(email).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu e-posta ile kayıtlı bir personel var.");
        }
        long id = staff.insert(email, displayName, passwords.encode(input.password()), true);
        staff.replaceRoles(id, roles);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("changed", List.of("email", "displayName", "roles", "password"));
        meta.put("email", email);
        meta.put("rolesAfter", roles);
        meta.put("mustChangePassword", true);
        audit.record(actorId, "STAFF_ACCOUNT_CREATE", "STAFF_ACCOUNT", Long.toString(id), meta);
        return get(id);
    }

    @Transactional
    public StaffView update(long actorId, long id, UpdateInput input) {
        if (input == null || input.version() == null) throw bad("Sürüm bilgisi gerekli.");
        Set<String> newRoles = roles(input.roles());
        String newName = displayName(input.displayName());
        staff.lockForAdminGuard(id);
        StaffRepository.StaffAccount account = staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if (account.version() != input.version()) throw stale();

        Set<String> oldRoles = staff.roles(id);
        boolean rolesChanged = !oldRoles.equals(newRoles);
        boolean nameChanged = !java.util.Objects.equals(account.displayName(), newName);
        if (!rolesChanged && !nameChanged) return view(account);

        if (rolesChanged && oldRoles.contains("ADMIN") && !newRoles.contains("ADMIN")) {
            if (id == actorId) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Kendi ADMIN rolünüzü kaldıramazsınız.");
            }
            requireAnotherActiveAdmin(id, "ACTIVE".equals(account.status()));
        }
        boolean escalation = rolesChanged && newRoles.contains("ADMIN") && !oldRoles.contains("ADMIN");
        if (escalation && approvalProperties.isStaffActionsEnabled()) {
            // Four-eyes: the role change waits for a second ADMIN/MANAGEMENT. Only the name (if any) is applied now.
            long versionAfter = input.version();
            if (nameChanged) {
                if (!staff.updateProfile(id, newName, input.version())) throw stale();
                versionAfter++;
                audit.record(actorId, "STAFF_ACCOUNT_UPDATE", "STAFF_ACCOUNT", Long.toString(id),
                    Map.of("changed", List.of("displayName")));
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("staffId", id);
            payload.put("rolesBefore", new ArrayList<>(new TreeSet<>(oldRoles)));
            payload.put("rolesAfter", new ArrayList<>(newRoles));
            payload.put("version", versionAfter);
            var request = approvals.request(ApprovalService.TYPE_STAFF_ROLE_ESCALATION, "staff:" + id, payload,
                null, null, actorId);
            return withPending(get(id), request.approval().approvalKey());
        }
        if (!staff.updateProfile(id, newName, input.version())) throw stale();
        List<String> changed = new ArrayList<>();
        Map<String, Object> meta = new LinkedHashMap<>();
        if (nameChanged) changed.add("displayName");
        if (rolesChanged) {
            staff.replaceRoles(id, newRoles);
            changed.add("roles");
            meta.put("rolesBefore", new TreeSet<>(oldRoles));
            meta.put("rolesAfter", new TreeSet<>(newRoles));
        }
        meta.put("changed", changed);
        audit.record(actorId, "STAFF_ACCOUNT_UPDATE", "STAFF_ACCOUNT", Long.toString(id), meta);
        return get(id);
    }

    @Transactional
    public StaffView deactivate(long actorId, long id) {
        staff.lockForAdminGuard(id);
        StaffRepository.StaffAccount account = staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if (id == actorId) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Kendi hesabınızı devre dışı bırakamazsınız.");
        }
        if ("DISABLED".equals(account.status())) return view(account);
        if (staff.roles(id).contains("ADMIN")) requireAnotherActiveAdmin(id, true);
        staff.setStatus(id, "DISABLED");
        int revoked = sessions.revokeAll(id);
        audit.record(actorId, "STAFF_ACCOUNT_DEACTIVATE", "STAFF_ACCOUNT", Long.toString(id),
            Map.of("changed", List.of("status"), "statusBefore", "ACTIVE", "statusAfter", "DISABLED",
                "sessionsRevoked", revoked));
        return get(id);
    }

    @Transactional
    public StaffView reactivate(long actorId, long id) {
        staff.lockForAdminGuard(id);
        StaffRepository.StaffAccount account = staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if ("ACTIVE".equals(account.status())) return view(account);
        staff.setStatus(id, "ACTIVE");
        audit.record(actorId, "STAFF_ACCOUNT_REACTIVATE", "STAFF_ACCOUNT", Long.toString(id),
            Map.of("changed", List.of("status"), "statusBefore", "DISABLED", "statusAfter", "ACTIVE"));
        return get(id);
    }

    /** Sets a new random temporary password; the plaintext is returned once and never stored. */
    @Transactional
    public ResetResult resetPassword(long actorId, long id) {
        staff.lockForAdminGuard(id);
        staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if (id == actorId) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kendi parolanızı sıfırlayamazsınız; parola değiştirme ekranını kullanın.");
        }
        if (approvalProperties.isStaffActionsEnabled()) {
            var request = approvals.request(ApprovalService.TYPE_STAFF_PASSWORD_RESET, "staff:" + id,
                Map.of("staffId", id), null, null, actorId);
            return new ResetResult(withPending(get(id), request.approval().approvalKey()), null);
        }
        return executeReset(actorId, id, null);
    }

    private ResetResult executeReset(long actorId, long id, String approvalKey) {
        String temporary = temporaryPassword();
        staff.setPassword(id, passwords.encode(temporary), true);
        int revoked = sessions.revokeAll(id);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("changed", List.of("password"));
        meta.put("mustChangePassword", true);
        meta.put("sessionsRevoked", revoked);
        if (approvalKey != null) meta.put("approval", approvalKey);
        audit.record(actorId, "STAFF_PASSWORD_RESET", "STAFF_ACCOUNT", Long.toString(id), meta);
        return new ResetResult(get(id), temporary);
    }

    /** Runs inside the approval decision transaction; the temporary password goes to the approver only. */
    @Transactional
    public ResetResult applyApprovedPasswordReset(long approverId, long id, String approvalKey) {
        staff.lockForAdminGuard(id);
        staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if (id == approverId) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kendi parolanızı sıfırlayamazsınız; parola değiştirme ekranını kullanın.");
        }
        // The temporary password is handed to the approver. A MANAGEMENT approver must never learn the
        // credentials of an ADMIN account (that would be a privilege escalation), so only an ADMIN may
        // approve the reset of an ADMIN. Rolls back and the request stays pending for an ADMIN or a rejection.
        if (staff.roles(id).contains("ADMIN") && !staff.roles(approverId).contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Bir ADMIN hesabının parola sıfırlamasını yalnız ADMIN rolündeki bir yönetici onaylayabilir.");
        }
        return executeReset(approverId, id, approvalKey);
    }

    @Transactional
    public void applyApprovedRoleEscalation(
        long approverId, long id, java.util.Collection<String> rolesBefore, java.util.Collection<String> rolesAfter,
        long version, String approvalKey
    ) {
        staff.lockForAdminGuard(id);
        StaffRepository.StaffAccount account = staff.findById(id).orElseThrow(StaffAdminService::notFound);
        Set<String> current = new TreeSet<>(staff.roles(id));
        if (account.version() != version || !current.equals(new TreeSet<>(rolesBefore))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Personel kaydı talepten sonra değişti; talebi reddedip yeniden oluşturun.");
        }
        Set<String> after = roles(new ArrayList<>(rolesAfter));
        if (!staff.updateProfile(id, account.displayName(), version)) throw stale();
        staff.replaceRoles(id, after);
        audit.record(approverId, "STAFF_ACCOUNT_UPDATE", "STAFF_ACCOUNT", Long.toString(id),
            Map.of("changed", List.of("roles"), "rolesBefore", current, "rolesAfter", after, "approval", approvalKey));
    }

    private static StaffView withPending(StaffView view, String approvalKey) {
        return new StaffView(view.id(), view.email(), view.displayName(), view.status(), view.roles(),
            view.mustChangePassword(), view.version(), view.createdAt(), view.updatedAt(), approvalKey,
            view.twoFactorEnabled(), view.twoFactorRequired());
    }

    /** Caller holds the admin row locks; verifies that some other active ADMIN would remain. */
    private void requireAnotherActiveAdmin(long id, boolean targetActive) {
        if (!targetActive) return; // an inactive admin does not count toward the active total
        if (staff.countActiveAdminsExcluding(id) < 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Sistemde en az bir aktif ADMIN hesabı kalmalıdır.");
        }
    }

    private StaffView view(StaffRepository.StaffAccount account) {
        return view(account, twoFactor.isEnabled(account.id()));
    }

    private StaffView view(StaffRepository.StaffAccount account, boolean twoFactorEnabled) {
        Set<String> roles = new TreeSet<>(staff.roles(account.id()));
        return new StaffView(
            account.id(), account.email(), account.displayName(), account.status(),
            roles, account.mustChangePassword(), account.version(),
            account.createdAt(), account.updatedAt(), null,
            twoFactorEnabled, twoFactor.requiredFor(roles)
        );
    }

    /**
     * Resets another member's second factor (lost device and recovery codes): removes the secret and
     * recovery codes and signs the member out everywhere. With {@code APPROVAL_STAFF_ACTIONS_ENABLED}
     * the reset waits for a second ADMIN/MANAGEMENT. A role that requires 2FA forces re-enrolment at the
     * next sign-in. Admins cannot reset their own second factor here.
     */
    @Transactional
    public StaffView resetTwoFactor(long actorId, long id) {
        staff.lockForAdminGuard(id);
        staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if (id == actorId) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kendi iki adımlı doğrulamanızı buradan sıfırlayamazsınız; Güvenlik ekranını kullanın.");
        }
        if (!twoFactor.isEnabled(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu personelde iki adımlı doğrulama açık değil.");
        }
        if (approvalProperties.isStaffActionsEnabled()) {
            var request = approvals.request(ApprovalService.TYPE_STAFF_TWO_FACTOR_RESET, "staff:" + id,
                Map.of("staffId", id), null, null, actorId);
            return withPending(get(id), request.approval().approvalKey());
        }
        twoFactor.resetByAdmin(actorId, id, null);
        return get(id);
    }

    /** Runs inside the approval decision transaction. */
    @Transactional
    public void applyApprovedTwoFactorReset(long approverId, long id, String approvalKey) {
        staff.lockForAdminGuard(id);
        staff.findById(id).orElseThrow(StaffAdminService::notFound);
        if (id == approverId) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kendi iki adımlı doğrulamanızı buradan sıfırlayamazsınız.");
        }
        twoFactor.resetByAdmin(approverId, id, approvalKey);
    }

    private static String normalizeEmail(String email) {
        try {
            return AccountValidation.normalizedEmail(email);
        } catch (IllegalArgumentException e) {
            throw bad("Geçerli bir e-posta adresi girin.");
        }
    }

    private static String displayName(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        if (trimmed.length() > 120) throw bad("Ad en fazla 120 karakter olabilir.");
        return trimmed;
    }

    private static Set<String> roles(List<String> input) {
        if (input == null || input.isEmpty()) throw bad("En az bir rol seçin.");
        Set<String> result = new TreeSet<>();
        for (String raw : input) {
            String role = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
            if (!StaffRepository.ALL_ROLES.contains(role)) throw bad("Geçersiz rol: " + role);
            result.add(role);
        }
        return result;
    }

    private static void validatePassword(String password) {
        try {
            AccountValidation.password(password);
        } catch (IllegalArgumentException e) {
            throw bad("Parola 10-128 karakter olmalıdır.");
        }
    }

    private static String temporaryPassword() {
        StringBuilder sb = new StringBuilder(20);
        for (int i = 0; i < 20; i++) sb.append(TEMP_ALPHABET.charAt(RANDOM.nextInt(TEMP_ALPHABET.length())));
        return sb.toString();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Personel bulunamadı.");
    }

    private static ResponseStatusException stale() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
            "Kayıt başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
    }

    public record CreateInput(String email, String displayName, List<String> roles, String password) {}
    public record UpdateInput(String displayName, List<String> roles, Long version) {}
    public record StaffView(
        long id, String email, String displayName, String status, Set<String> roles,
        boolean mustChangePassword, long version, OffsetDateTime createdAt, OffsetDateTime updatedAt,
        String pendingApprovalKey, boolean twoFactorEnabled, boolean twoFactorRequired
    ) {}
    public record ResetResult(StaffView staff, String temporaryPassword) {}
    public record PageResult<T>(List<T> items, int page, int size, long total) {}
}
