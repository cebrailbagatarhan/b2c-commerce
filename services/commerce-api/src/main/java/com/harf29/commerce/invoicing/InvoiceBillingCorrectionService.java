package com.harf29.commerce.invoicing;

import com.harf29.commerce.checkout.CheckoutException;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Admin-only, audited "fatura bilgisi düzelt" for paid orders whose invoice information is missing
 * (old orders, {@code NEEDS_INFORMATION}) or wrong. Historical data is never derived from the
 * current customer profile: an administrator supplies the values and the reason.
 *
 * <p>Allowed only while no invoice is ISSUED (or CANCELLED) and none is being issued right now. The
 * order row is locked, so a correction can never race a worker that is building the payload's
 * order snapshot into a legal document. Before/after are stored as masked summaries
 * ({@code invoice_billing_corrections}); the audit event carries field names and the reason, never values.
 */
@Service
public class InvoiceBillingCorrectionService {
    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final InvoiceDocumentService documents;
    private final ObjectMapper json;

    public InvoiceBillingCorrectionService(
        JdbcTemplate jdbc, StaffAuditRepository audit, InvoiceDocumentService documents, ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.documents = documents;
        this.json = json;
    }

    public record Result(boolean changed, List<String> changedFields, String preparationStatus) {}

    @Transactional
    public Result correct(long staffId, String orderKey, BillingProfile input, String reason) {
        String why = reason == null ? "" : reason.trim();
        if (why.length() < 10 || why.length() > 1000) {
            throw new InvoiceException(HttpStatus.BAD_REQUEST, "Gerekçe en az 10, en fazla 1000 karakter olmalıdır.");
        }
        if (input == null) throw new InvoiceException(HttpStatus.BAD_REQUEST, "Fatura bilgisi gereklidir.");
        BillingProfile profile;
        try {
            profile = BillingProfile.validate(input);
        } catch (CheckoutException e) {
            throw new InvoiceException(e.status(), e.getMessage());
        }
        var order = jdbc.query("""
            select id, status, billing_profile_snapshot::text from commerce_orders where order_key = ? for update
            """, (rs, n) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getString(3)}, orderKey)
            .stream().findFirst().orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        long orderId = (Long) order[0];
        if (!"PAID".equals(order[1])) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Yalnız ödenmiş siparişin fatura bilgisi düzeltilebilir.");
        }
        String docStatus = jdbc.query("select status from invoice_documents where order_id = ? and kind = 'SALE' for update",
            (rs, n) -> rs.getString(1), orderId).stream().findFirst().orElse(null);
        if (docStatus != null && List.of("ISSUED", "CANCELLED", "IN_PROGRESS").contains(docStatus)) {
            throw new InvoiceException(HttpStatus.CONFLICT,
                "IN_PROGRESS".equals(docStatus)
                    ? "Fatura şu anda düzenleniyor; birkaç dakika sonra tekrar deneyin."
                    : "Fatura düzenlendikten sonra fatura bilgisi değiştirilemez.");
        }
        BillingProfile before = order[2] == null ? null : json.readValue((String) order[2], BillingProfile.class);
        List<String> changed = changedFields(before, profile);
        if (changed.isEmpty()) {
            return new Result(false, List.of(), currentPreparation(orderId));
        }
        jdbc.update("update commerce_orders set billing_profile_snapshot = ?::jsonb where id = ?",
            json.writeValueAsString(profile), orderId);
        Long correctionId = jdbc.queryForObject("""
            insert into invoice_billing_corrections(order_id, staff_account_id, reason, changed_fields, before_summary, after_summary)
            values (?, ?, ?, ?::text[], ?::jsonb, ?::jsonb) returning id
            """, Long.class, orderId, staffId, why, "{" + String.join(",", changed) + "}",
            json.writeValueAsString(summary(before)), json.writeValueAsString(summary(profile)));
        jdbc.update("update invoice_preparations set status = 'WAITING_PROVIDER' where order_id = ? and status = 'NEEDS_INFORMATION'",
            orderId);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("correctionId", correctionId);
        metadata.put("changedFields", changed);
        metadata.put("reason", why);
        audit.record(staffId, "INVOICE_BILLING_CORRECTED", "ORDER", orderKey, metadata);
        documents.enqueueAutoIfEnabled(orderId);
        return new Result(true, changed, currentPreparation(orderId));
    }

    private String currentPreparation(long orderId) {
        return jdbc.query("select status from invoice_preparations where order_id = ?",
            (rs, n) -> rs.getString(1), orderId).stream().findFirst().orElse("NOT_PREPARED");
    }

    static List<String> changedFields(BillingProfile before, BillingProfile after) {
        List<String> fields = new ArrayList<>();
        if (before == null || !Objects.equals(before.type(), after.type())) fields.add("type");
        if (before == null ? after.companyName() != null : !Objects.equals(before.companyName(), after.companyName())) fields.add("companyName");
        if (before == null ? after.taxOffice() != null : !Objects.equals(before.taxOffice(), after.taxOffice())) fields.add("taxOffice");
        if (before == null ? after.taxId() != null : !Objects.equals(before.taxId(), after.taxId())) fields.add("taxId");
        return fields;
    }

    /** Masked summary: no company name, tax office or full identity number is duplicated. */
    static Map<String, Object> summary(BillingProfile profile) {
        Map<String, Object> summary = new LinkedHashMap<>();
        if (profile == null) {
            summary.put("missing", true);
            return summary;
        }
        summary.put("type", profile.type());
        summary.put("hasCompanyName", profile.companyName() != null);
        summary.put("hasTaxOffice", profile.taxOffice() != null);
        String id = profile.taxId();
        summary.put("taxId", id == null ? null : "*".repeat(Math.max(0, id.length() - 2)) + id.substring(Math.max(0, id.length() - 2)));
        return summary;
    }
}
