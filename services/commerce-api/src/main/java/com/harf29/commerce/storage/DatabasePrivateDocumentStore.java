package com.harf29.commerce.storage;

import java.io.InputStream;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Backend {@code database}: the bytes stay in the {@code bytea} column of the row that owns the document, so they are
 * covered by the normal database backup. The owning row (with its metadata) must already exist; {@code put} fills
 * its content column inside the caller's transaction.
 */
public final class DatabasePrivateDocumentStore implements PrivateDocumentStore {
    public static final String BACKEND = "database";

    private final JdbcTemplate jdbc;

    public DatabasePrivateDocumentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String backend() {
        return BACKEND;
    }

    private record Target(String update, String clear, String select, Object[] args) {}

    private static Target target(String key) {
        PrivateDocumentKeys.validate(key);
        String[] parts = key.split("/");
        long id = Long.parseLong(parts[1]);
        return switch (parts[0]) {
            case PrivateDocumentKeys.INVOICE -> new Target(
                "update invoice_document_files set content = ? where document_id = ? and format = ?",
                "update invoice_document_files set content = null where document_id = ? and format = ?",
                "select content from invoice_document_files where document_id = ? and format = ?",
                new Object[] {id, parts[2]});
            case PrivateDocumentKeys.CARRIER_LABEL -> new Target(
                "update carrier_shipments set label_content = ? where id = ?",
                "update carrier_shipments set label_content = null where id = ?",
                "select label_content from carrier_shipments where id = ?",
                new Object[] {id});
            default -> new Target(
                "update catalog_export_files set content = ? where job_id = ?",
                "update catalog_export_files set content = null where job_id = ?",
                "select content from catalog_export_files where job_id = ?",
                new Object[] {id});
        };
    }

    @Override
    public void put(String key, String contentType, InputStream content, long size) {
        Target t = target(key);
        int updated = jdbc.update(t.update(), ps -> {
            ps.setBinaryStream(1, content, size);
            for (int i = 0; i < t.args().length; i++) ps.setObject(i + 2, t.args()[i]);
        });
        if (updated != 1) throw new IllegalStateException("No owning row for private document key.");
    }

    @Override
    public Optional<byte[]> get(String key) {
        Target t = target(key);
        return jdbc.query(t.select(), (rs, n) -> rs.getBytes(1), t.args()).stream()
            .filter(bytes -> bytes != null).findFirst();
    }

    @Override
    public void delete(String key) {
        Target t = target(key);
        jdbc.update(t.clear(), t.args());
    }

    @Override
    public boolean exists(String key) {
        return get(key).isPresent();
    }
}
