package com.harf29.commerce.system;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Warning/critical thresholds for the operations health report. Every value is
 * overridable with an environment variable (see docs/development/ORTAM_DEGISKENLERI.md).
 */
@ConfigurationProperties(prefix = "system-health")
public record SystemHealthProperties(
    int deadWarning,
    int deadCritical,
    int paymentDeadCritical,
    long backlogWarning,
    long backlogCritical,
    long ageWarningSeconds,
    long ageCriticalSeconds,
    long reservationGraceSeconds,
    long syncStaleWarningHours,
    long syncStaleCriticalHours,
    int syncFailedWarning,
    int syncFailedCritical,
    long cacheSeconds
) {
    public SystemHealthProperties {
        if (deadWarning <= 0) deadWarning = 1;
        if (deadCritical <= 0) deadCritical = 10;
        if (paymentDeadCritical <= 0) paymentDeadCritical = 1;
        if (backlogWarning <= 0) backlogWarning = 100;
        if (backlogCritical <= 0) backlogCritical = 1000;
        if (ageWarningSeconds <= 0) ageWarningSeconds = 300;
        if (ageCriticalSeconds <= 0) ageCriticalSeconds = 1800;
        if (reservationGraceSeconds < 0) reservationGraceSeconds = 120;
        if (syncStaleWarningHours <= 0) syncStaleWarningHours = 6;
        if (syncStaleCriticalHours <= 0) syncStaleCriticalHours = 24;
        if (syncFailedWarning <= 0) syncFailedWarning = 1;
        if (syncFailedCritical <= 0) syncFailedCritical = 5;
        if (cacheSeconds <= 0) cacheSeconds = 15;
    }
}
