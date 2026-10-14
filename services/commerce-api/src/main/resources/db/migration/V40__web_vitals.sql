-- Field web vitals (RUM, N20). Anonymous hourly histograms: one counter row per
-- (hour, route template, metric, device class, histogram bucket). No raw events, no URL, no query
-- string, no IP, no user agent, no cookie or any identifier is stored. The 75th percentile (the value
-- Google's thresholds are defined on) is computed from the bucket counts; bucket edges live in
-- WebVitalsRules and include Google's "good" and "poor" thresholds, so ratings are exact.
-- Rows older than webvitals.retention.days are deleted by WebVitalsRetentionWorker.
create table web_vitals_hourly (
    bucket_hour timestamptz not null,
    route varchar(64) not null,
    metric varchar(8) not null,
    device varchar(8) not null,
    bucket smallint not null,
    samples bigint not null default 0,
    primary key (bucket_hour, route, metric, device, bucket),
    constraint ck_web_vitals_hourly_route check (route like '/%'),
    constraint ck_web_vitals_hourly_metric check (metric in ('LCP', 'INP', 'CLS', 'TTFB', 'FCP')),
    constraint ck_web_vitals_hourly_device check (device in ('mobile', 'desktop')),
    constraint ck_web_vitals_hourly_bucket check (bucket between 0 and 31),
    constraint ck_web_vitals_hourly_samples check (samples >= 0)
);

-- Retention deletes by hour; the admin read filters by hour range first.
create index ix_web_vitals_hourly_hour on web_vitals_hourly(bucket_hour);
