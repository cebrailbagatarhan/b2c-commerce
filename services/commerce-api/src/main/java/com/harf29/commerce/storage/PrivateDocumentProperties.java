package com.harf29.commerce.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "private-documents")
public class PrivateDocumentProperties {
    /** Where NEW documents are written: {@code database} (default) or {@code s3}. Old rows are read from their own backend. */
    private String backend = "database";
    private final S3 s3 = new S3();
    private final Backfill backfill = new Backfill();
    private final Sweeper sweeper = new Sweeper();

    public String getBackend() { return backend; }
    public void setBackend(String backend) { this.backend = backend == null ? "database" : backend.trim().toLowerCase(java.util.Locale.ROOT); }
    public S3 getS3() { return s3; }
    public Backfill getBackfill() { return backfill; }
    public Sweeper getSweeper() { return sweeper; }

    public static class S3 {
        private boolean enabled;
        private String endpoint;
        private String region = "us-east-1";
        private String bucket;
        private String prefix = "private/";
        private String accessKey;
        private String secretKey;
        private boolean pathStyle = true;
        /** AES256, aws:kms or none (none only for local stacks without server-side encryption). */
        private String sse = "AES256";
        private String kmsKeyId;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
        public String getRegion() { return region; }
        public void setRegion(String region) { this.region = region; }
        public String getBucket() { return bucket; }
        public void setBucket(String bucket) { this.bucket = bucket; }
        public String getPrefix() { return prefix; }
        public void setPrefix(String prefix) { this.prefix = prefix; }
        public String getAccessKey() { return accessKey; }
        public void setAccessKey(String accessKey) { this.accessKey = accessKey; }
        public String getSecretKey() { return secretKey; }
        public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
        public boolean isPathStyle() { return pathStyle; }
        public void setPathStyle(boolean pathStyle) { this.pathStyle = pathStyle; }
        public String getSse() { return sse; }
        public void setSse(String sse) { this.sse = sse; }
        public String getKmsKeyId() { return kmsKeyId; }
        public void setKmsKeyId(String kmsKeyId) { this.kmsKeyId = kmsKeyId; }
    }

    public static class Sweeper {
        /** Off by default. */
        private boolean enabled;
        /** Default true: only reports what would be deleted. */
        private boolean dryRun = true;
        /** Objects younger than this are never deleted (a put may precede its row's commit). */
        private int graceHours = 24;
        private int pageSize = 500;
        /** Safety cap on deletions per run. */
        private int maxDeletes = 1000;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isDryRun() { return dryRun; }
        public void setDryRun(boolean dryRun) { this.dryRun = dryRun; }
        public int getGraceHours() { return graceHours; }
        public void setGraceHours(int graceHours) { this.graceHours = graceHours; }
        public int getPageSize() { return pageSize; }
        public void setPageSize(int pageSize) { this.pageSize = pageSize; }
        public int getMaxDeletes() { return maxDeletes; }
        public void setMaxDeletes(int maxDeletes) { this.maxDeletes = maxDeletes; }
    }

    public static class Backfill {
        /** One-shot run at start-up; off by default. */
        private boolean enabled;
        /** Default true: reports what would be copied without writing anything. */
        private boolean dryRun = true;
        private int batchSize = 100;
        /** 0 = no limit; otherwise at most this many rows per run. */
        private int maxRows;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isDryRun() { return dryRun; }
        public void setDryRun(boolean dryRun) { this.dryRun = dryRun; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public int getMaxRows() { return maxRows; }
        public void setMaxRows(int maxRows) { this.maxRows = maxRows; }
    }
}
