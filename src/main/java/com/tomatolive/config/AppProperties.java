package com.tomatolive.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "tomato")
public record AppProperties(
        String jwtSecret,
        int accessMinutes,
        int refreshDays,
        int evalRefreshHours,
        String webhookSecret,
        long webhookToleranceSeconds,
        boolean evalMode,
        double etaSpeedKmh,
        double dispatchRadiusKm,
        long dispatchMaxWaitSeconds,
        int offerTtlSeconds,
        int riderOfflineSeconds,
        int dispatchRetrySeconds,
        int surgeRetrySeconds,
        long outboxIntervalMs,
        boolean bootstrapAdmin,
        String adminEmail,
        String adminPassword,
        boolean demoSeed,
        String corsOrigins,
        int deliveryFeePaise,
        int taxPercent
) {
}
