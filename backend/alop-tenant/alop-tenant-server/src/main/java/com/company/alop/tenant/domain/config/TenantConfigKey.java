package com.company.alop.tenant.domain.config;

import java.util.regex.Pattern;

/** Well-known tenant configuration keys and format validation rules. */
public final class TenantConfigKey {
    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,127}$");

    public static final String TIMEZONE = "tenant.timezone";
    public static final String CURRENCY = "tenant.currency";
    public static final String LOCALE = "tenant.locale";
    public static final String PASSWORD_POLICY = "security.password.policy";
    public static final String SESSION_TTL_MINUTES = "security.session.ttl_minutes";
    public static final String RETENTION_DAYS = "data.retention.days";
    public static final String LEGAL_HOLD_ENABLED = "data.legal_hold.enabled";

    private TenantConfigKey() {
    }

    public static String requireValid(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("configKey is required");
        }
        String trimmed = key.trim();
        if (!KEY_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid configKey format: " + trimmed);
        }
        return trimmed;
    }
}
