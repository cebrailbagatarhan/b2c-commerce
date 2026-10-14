package com.harf29.commerce.orderexport;

import java.util.Optional;

/** Default gateway: never fakes success. Jobs wait (PENDING) until a real adapter is configured. */
public class DisabledOrderExportGateway implements OrderExportGateway {
    public static final String ID = "disabled";
    public static final String MESSAGE = "ERP bağlantısı yapılandırılmadı";

    @Override
    public String providerId() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public ExportReceipt export(OrderExportPayload payload) {
        throw new IllegalStateException(MESSAGE);
    }

    @Override
    public Optional<ExportReceipt> findByExternalKey(String externalKey) {
        throw new IllegalStateException(MESSAGE);
    }
}
