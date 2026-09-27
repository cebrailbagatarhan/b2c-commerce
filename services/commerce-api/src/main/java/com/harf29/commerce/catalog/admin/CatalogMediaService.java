package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.cache.CatalogCacheInvalidationCoordinator;
import com.harf29.commerce.search.SearchIndexOutboxRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CatalogMediaService {
    private static final long IMAGE_MAX_INPUT = 10L * 1024L * 1024L;
    private static final long VIDEO_MAX_INPUT = 25L * 1024L * 1024L;
    private static final long VIDEO_MAX_OUTPUT = 15L * 1024L * 1024L;
    private static final int IMAGE_MAX_DIMENSION = 1600;
    private static final long VIDEO_MAX_DURATION_MS = 15_000;

    private final JdbcTemplate jdbc;
    private final CatalogCacheInvalidationCoordinator cache;
    private final SearchIndexOutboxRepository search;
    private final StaffAuditRepository audit;

    public CatalogMediaService(
        JdbcTemplate jdbc,
        CatalogCacheInvalidationCoordinator cache,
        SearchIndexOutboxRepository search,
        StaffAuditRepository audit
    ) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.search = search;
        this.audit = audit;
    }

    public List<MediaRow> list(long productId) {
        ensureProduct(productId);
        return jdbc.query("""
            select id, product_id, media_kind, original_filename, content_type,
                   original_byte_size, byte_size, width, height, duration_ms,
                   alt_text, sort_order, optimized, created_at
            from catalog_media_assets
            where product_id = ?
            order by case when media_kind = 'IMAGE' then 0 else 1 end, sort_order, id
            """,
            (rs, rowNum) -> new MediaRow(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getString("media_kind"),
                rs.getString("original_filename"),
                rs.getString("content_type"),
                rs.getLong("original_byte_size"),
                rs.getLong("byte_size"),
                rs.getInt("width"),
                rs.getInt("height"),
                (Long) rs.getObject("duration_ms"),
                rs.getString("alt_text"),
                rs.getInt("sort_order"),
                rs.getBoolean("optimized"),
                "/api/v1/catalog/media/" + rs.getLong("id"),
                rs.getObject("created_at", OffsetDateTime.class)
            ),
            productId
        );
    }

    @Transactional
    public MediaRow upload(
        long staffId,
        long productId,
        MultipartFile file,
        String requestedKind,
        int sortOrder,
        String altText
    ) {
        ensureProduct(productId);
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Medya dosyası zorunludur.");
        }

        String kind = requestedKind == null ? "" : requestedKind.trim().toUpperCase(Locale.ROOT);
        Processed processed;
        if ("IMAGE".equals(kind)) {
            if (sortOrder < 0 || sortOrder > 2) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Görsel sırası 0-2 arasında olmalı.");
            }
            processed = optimizeImage(file);
        } else if ("VIDEO".equals(kind)) {
            if (sortOrder != 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ürün videosu tek slot kullanır.");
            }
            processed = optimizeVideo(file);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Medya türü IMAGE veya VIDEO olmalı.");
        }

        Long replaced = jdbc.query("""
            select id from catalog_media_assets
            where product_id = ? and media_kind = ? and sort_order = ?
            for update
            """,
            (rs, rowNum) -> rs.getLong(1),
            productId, kind, sortOrder
        ).stream().findFirst().orElse(null);

        if (replaced != null) {
            jdbc.update("delete from catalog_product_images where storage_key = ?", "db-media:" + replaced);
            jdbc.update("delete from catalog_media_assets where id = ?", replaced);
        }

        Long id = jdbc.queryForObject("""
            insert into catalog_media_assets(
                product_id, media_kind, original_filename, content_type, storage_key,
                original_byte_size, byte_size, width, height, duration_ms,
                alt_text, sort_order, optimized, content
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?)
            returning id
            """,
            Long.class,
            productId,
            kind,
            safeFilename(file.getOriginalFilename()),
            processed.contentType(),
            "db-media:" + UUID.randomUUID(),
            file.getSize(),
            processed.bytes().length,
            processed.width(),
            processed.height(),
            processed.durationMs(),
            emptyToNull(altText),
            sortOrder,
            processed.bytes()
        );
        if (id == null) throw new IllegalStateException("Media id was not returned.");

        if ("IMAGE".equals(kind)) {
            jdbc.update("delete from catalog_product_images where product_id = ? and sort_order = ?", productId, sortOrder);
            jdbc.update("""
                insert into catalog_product_images(
                    product_id, storage_key, cdn_url, media_type, byte_size,
                    width, height, alt_text, sort_order
                )
                values (?, ?, ?, 'image/jpeg', ?, ?, ?, ?, ?)
                """,
                productId,
                "db-media:" + id,
                "/api/v1/catalog/media/" + id,
                processed.bytes().length,
                processed.width(),
                processed.height(),
                emptyToNull(altText),
                sortOrder
            );
        }

        changed(productId);
        audit.record(
            staffId,
            "CATALOG_MEDIA_UPLOAD",
            "CATALOG_PRODUCT",
            String.valueOf(productId),
            java.util.Map.of(
                "kind", kind,
                "sortOrder", sortOrder,
                "optimizedBytes", processed.bytes().length
            )
        );
        return list(productId).stream().filter(row -> row.id() == id).findFirst().orElseThrow();
    }

    @Transactional
    public void delete(long staffId, long mediaId) {
        MediaOwner owner = jdbc.query("""
            select product_id, media_kind from catalog_media_assets where id = ? for update
            """,
            (rs, rowNum) -> new MediaOwner(rs.getLong("product_id"), rs.getString("media_kind")),
            mediaId
        ).stream().findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Medya bulunamadı.")
        );

        jdbc.update("delete from catalog_product_images where storage_key = ?", "db-media:" + mediaId);
        jdbc.update("delete from catalog_media_assets where id = ?", mediaId);
        changed(owner.productId());
        audit.record(
            staffId,
            "CATALOG_MEDIA_DELETE",
            "CATALOG_MEDIA",
            String.valueOf(mediaId),
            java.util.Map.of("productId", owner.productId(), "kind", owner.kind())
        );
    }

    public StoredMedia read(long mediaId) {
        return jdbc.query("""
            select content_type, content, byte_size
            from catalog_media_assets
            where id = ?
            """,
            (rs, rowNum) -> new StoredMedia(
                rs.getString("content_type"),
                rs.getBytes("content"),
                rs.getLong("byte_size")
            ),
            mediaId
        ).stream().findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Medya bulunamadı.")
        );
    }

    private Processed optimizeImage(MultipartFile file) {
        if (file.getSize() <= 0 || file.getSize() > IMAGE_MAX_INPUT) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Görsel en fazla 10 MB olabilir.");
        }
        try {
            BufferedImage source = ImageIO.read(file.getInputStream());
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Görsel dosyası okunamadı.");
            }

            double scale = Math.min(
                1.0,
                (double) IMAGE_MAX_DIMENSION / Math.max(source.getWidth(), source.getHeight())
            );
            int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
            BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = output.createGraphics();
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, width, height, null);
            graphics.dispose();

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
            if (!writers.hasNext()) throw new IllegalStateException("JPEG encoder unavailable.");
            ImageWriter writer = writers.next();
            try (ImageOutputStream stream = ImageIO.createImageOutputStream(bytes)) {
                writer.setOutput(stream);
                ImageWriteParam params = writer.getDefaultWriteParam();
                params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                params.setCompressionQuality(0.82f);
                writer.write(null, new IIOImage(output, null, null), params);
            } finally {
                writer.dispose();
            }
            return new Processed("image/jpeg", bytes.toByteArray(), width, height, null);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Görsel optimize edilemedi.", exception);
        }
    }

    private Processed optimizeVideo(MultipartFile file) {
        if (file.getSize() <= 0 || file.getSize() > VIDEO_MAX_INPUT) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Video en fazla 25 MB olabilir.");
        }
        Path input = null;
        Path output = null;
        try {
            input = Files.createTempFile("29harf-video-in-", ".mp4");
            output = Files.createTempFile("29harf-video-out-", ".mp4");
            file.transferTo(input);

            run(List.of(
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
                "-i", input.toString(),
                "-t", "15",
                "-vf", "scale=min(1280\\,iw):-2",
                "-map", "0:v:0",
                "-map", "0:a:0?",
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-crf", "28",
                "-c:a", "aac",
                "-b:a", "96k",
                "-ac", "2",
                "-movflags", "+faststart",
                output.toString()
            ), "Video optimize edilemedi.");

            byte[] bytes = Files.readAllBytes(output);
            if (bytes.length == 0 || bytes.length > VIDEO_MAX_OUTPUT) {
                throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Optimize edilmiş video 15 MB sınırını aşıyor."
                );
            }

            String dimensions = runAndCapture(List.of(
                "ffprobe", "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=width,height",
                "-of", "csv=s=x:p=0", output.toString()
            ), "Video boyutları okunamadı.").trim();
            String[] parts = dimensions.split("x");
            if (parts.length != 2) throw new IllegalStateException("Unexpected video dimensions.");
            int width = Integer.parseInt(parts[0].trim());
            int height = Integer.parseInt(parts[1].trim());

            String durationText = runAndCapture(List.of(
                "ffprobe", "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                output.toString()
            ), "Video süresi okunamadı.").trim();
            long durationMs = Math.round(Double.parseDouble(durationText) * 1000.0);
            durationMs = Math.min(durationMs, VIDEO_MAX_DURATION_MS);
            if (durationMs <= 0) throw new IllegalStateException("Invalid video duration.");

            return new Processed("video/mp4", bytes, width, height, durationMs);
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "Video işlenemedi. MP4/H.264 uyumlu kısa bir video yükle.",
                exception
            );
        } finally {
            deleteQuietly(input);
            deleteQuietly(output);
        }
    }

    private static void run(List<String> command, String message) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output = process.getInputStream().readAllBytes();
        int exit = process.waitFor();
        if (exit != 0) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                message + " " + truncate(new String(output, java.nio.charset.StandardCharsets.UTF_8))
            );
        }
    }

    private static String runAndCapture(List<String> command, String message) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output = process.getInputStream().readAllBytes();
        int exit = process.waitFor();
        if (exit != 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
        }
        return new String(output, java.nio.charset.StandardCharsets.UTF_8);
    }

    private void changed(long productId) {
        search.enqueue(productId);
        cache.invalidateAfterCommit();
    }

    private void ensureProduct(long productId) {
        Integer count = jdbc.queryForObject(
            "select count(*) from catalog_products where id = ?",
            Integer.class,
            productId
        );
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
        }
    }

    private static String safeFilename(String value) {
        if (value == null || value.isBlank()) return null;
        String filename = Path.of(value).getFileName().toString();
        return filename.length() <= 255 ? filename : filename.substring(filename.length() - 255);
    }

    private static String emptyToNull(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500);
    }

    private static String truncate(String value) {
        String normalized = value == null ? "" : value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 300 ? normalized : normalized.substring(0, 300);
    }

    private static void deleteQuietly(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    public record MediaRow(
        long id,
        long productId,
        String kind,
        String originalFilename,
        String contentType,
        long originalByteSize,
        long byteSize,
        int width,
        int height,
        Long durationMs,
        String altText,
        int sortOrder,
        boolean optimized,
        String url,
        OffsetDateTime createdAt
    ) {}

    public record StoredMedia(String contentType, byte[] content, long byteSize) {}

    private record Processed(
        String contentType,
        byte[] bytes,
        int width,
        int height,
        Long durationMs
    ) {}

    private record MediaOwner(long productId, String kind) {}
}
