package com.harf29.commerce.invoicing;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InvoicePreparationService {
    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final InvoiceDocumentService documents;

    public InvoicePreparationService(JdbcTemplate jdbc, StaffAuditRepository audit, InvoiceDocumentService documents) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.documents = documents;
    }

    @Transactional
    public void preparePaid(long orderId, Long staffId) {
        var orders = jdbc.query("""
            select order_key, status, billing_profile_snapshot is not null as has_profile
            from commerce_orders where id = ? for update
            """, (rs, n) -> new OrderState(rs.getString("order_key"), rs.getString("status"), rs.getBoolean("has_profile")), orderId);
        if (orders.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı.");
        var order = orders.getFirst();
        if (!"PAID".equals(order.status())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Yalnız ödenmiş sipariş için fatura hazırlığı yapılabilir.");
        String state = order.hasProfile() ? "WAITING_PROVIDER" : "NEEDS_INFORMATION";
        int inserted = jdbc.update("""
            insert into invoice_preparations(order_id, status) values (?, ?)
            on conflict (order_id) do nothing
            """, orderId, state);
        if (inserted == 1) {
            audit.record(staffId, "INVOICE_PREPARED", "ORDER", order.key(), Map.of("status", state));
            // Queues the document job only when INVOICE_AUTO_ISSUE is on; otherwise staff issue from /faturalar.
            if ("WAITING_PROVIDER".equals(state)) documents.enqueueAutoIfEnabled(orderId);
        }
        // The provider call happens in InvoiceWorker; no invoice number or issued status is ever faked here.
    }

    @Transactional
    public CustomerStatus prepare(String orderKey, long staffId) {
        Long id = jdbc.query("select id from commerce_orders where order_key = ?", (rs, n) -> rs.getLong(1), orderKey)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        preparePaid(id, staffId);
        return customerStatus(id);
    }

    @Transactional(readOnly = true)
    public Overview list(int limit) {
        List<InvoiceRow> items = jdbc.query("""
            select o.order_key, o.grand_total, o.currency, o.paid_at,
                   o.billing_profile_snapshot->>'type' as billing_type,
                   o.billing_profile_snapshot->>'companyName' as company_name,
                   coalesce(p.status, case when o.billing_profile_snapshot is null
                       then 'NEEDS_INFORMATION' else 'NOT_PREPARED' end) as invoice_status,
                   p.created_at as prepared_at,
                   d.status as document_status, d.document_number, d.ettn::text as ettn, d.error_class, d.error_code,
                   d.attempts, d.next_attempt_at, d.issued_at, d.trigger_source
            from commerce_orders o left join invoice_preparations p on p.order_id = o.id
                 left join invoice_documents d on d.order_id = o.id and d.kind = 'SALE'
            where o.status = 'PAID' order by o.id desc limit ?
            """, (rs, n) -> new InvoiceRow(rs.getString("order_key"), rs.getBigDecimal("grand_total"), rs.getString("currency"),
                rs.getObject("paid_at", OffsetDateTime.class), rs.getString("billing_type"), rs.getString("company_name"),
                rs.getString("invoice_status"), rs.getObject("prepared_at", OffsetDateTime.class),
                rs.getString("document_status"), rs.getString("document_number"), rs.getString("ettn"),
                rs.getString("error_class"), rs.getString("error_code"), (Integer) rs.getObject("attempts"),
                rs.getObject("next_attempt_at", OffsetDateTime.class), rs.getObject("issued_at", OffsetDateTime.class),
                rs.getString("trigger_source")), Math.max(1, Math.min(limit, 200)));
        boolean enabled = documents.providerEnabled();
        return new Overview(enabled, enabled, enabled
            ? "Fatura sağlayıcısı etkin. Fatura kesme isteği kuyruğa alınır; belge işçi tarafından düzenlenir."
            : "E-fatura/e-arşiv entegratörü bağlanmadı. Hazırlık kaydı fatura kesmez veya göndermez.", items);
    }

    @Transactional(readOnly = true)
    public CustomerStatus customerStatus(long orderId) {
        return jdbc.query("""
            select o.status, o.billing_profile_snapshot is not null as has_profile, p.status as invoice_status
            from commerce_orders o left join invoice_preparations p on p.order_id = o.id where o.id = ?
            """, (rs, n) -> {
                var document = documents.stateForOrder(orderId).orElse(null);
                if (document != null && "PAID".equals(rs.getString("status"))) {
                    if ("ISSUED".equals(document.status())) {
                        boolean available = document.hasPdf() && documents.providerEnabled();
                        return new CustomerStatus("ISSUED", available, available
                            ? "Faturanız düzenlendi. Aşağıdan indirebilirsiniz."
                            : "Faturanız düzenlendi.");
                    }
                    if ("CANCELLED".equals(document.status())) {
                        // Voided by a cancellation document; that document is listed separately.
                        return new CustomerStatus("CANCELLED", false, "Bu sipariş için düzenlenen fatura iptal edildi.");
                    }
                    if (!"CANCELLED".equals(document.status())) {
                        return new CustomerStatus("PREPARING", false,
                            List.of("REJECTED", "DEAD").contains(document.status())
                                ? "Faturanızın düzenlenmesi için ekibimiz inceleme yapıyor."
                                : "Faturanız hazırlanıyor.");
                    }
                }
                String state;
                if (!"PAID".equals(rs.getString("status"))) state = "NOT_APPLICABLE";
                else if (!rs.getBoolean("has_profile")) state = "NEEDS_INFORMATION";
                else state = rs.getString("invoice_status") == null ? "NOT_PREPARED" : rs.getString("invoice_status");
                String message = switch (state) {
                    case "NOT_APPLICABLE" -> "Bu sipariş için indirilebilir fatura bulunmuyor.";
                    case "NEEDS_INFORMATION" -> "Fatura bilgilerinizin kontrol edilmesi gerekiyor. Lütfen destek ekibiyle iletişime geçin.";
                    default -> "Faturanız henüz düzenlenmedi. Hazır olduğunda siparişinizle ilişkilendirilecek.";
                };
                return new CustomerStatus(state, false, message);
            }, orderId).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private record OrderState(String key, String status, boolean hasProfile) {}
    public record CustomerStatus(String status, boolean documentAvailable, String message) {}
    public record InvoiceRow(String orderKey, BigDecimal grandTotal, String currency, OffsetDateTime paidAt,
        String billingType, String companyName, String status, OffsetDateTime preparedAt,
        String documentStatus, String documentNumber, String ettn, String errorClass, String errorCode,
        Integer attempts, OffsetDateTime nextAttemptAt, OffsetDateTime issuedAt, String triggerSource) {}
    public record Overview(boolean providerConfigured, boolean issuanceEnabled, String message, List<InvoiceRow> items) {}
}
