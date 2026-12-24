package com.company.alop.infra.domain.config;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.ConfigValueType;
import com.company.alop.infra.domain.model.InfraErrors;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain aggregate for a versioned tenant configuration entry with optimistic concurrency control.
 */
public final class ConfigRecord {

    private final long id;
    private final long tenantId;
    private final String configKey;
    private String configValue;
    private ConfigValueType valueType;
    private String status;
    private int version;
    private Instant updatedAt;

    public ConfigRecord(
            long id,
            long tenantId,
            String configKey,
            String configValue,
            ConfigValueType valueType,
            String status,
            int version,
            Instant updatedAt) {
        if (tenantId <= 0) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
        if (configKey == null || configKey.isBlank()) {
            throw new IllegalArgumentException("configKey must not be blank");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.configKey = configKey.trim();
        this.valueType = Objects.requireNonNull(valueType, "valueType must not be null");
        validateValue(configValue, this.valueType);
        this.configValue = configValue;
        this.status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim();
        this.version = version;
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public static ConfigRecord create(
            long id, long tenantId, String configKey, String configValue, ConfigValueType valueType, Instant now) {
        return new ConfigRecord(id, tenantId, configKey, configValue, valueType, "ACTIVE", 0, now);
    }

    /** Updates value and type under optimistic version CAS. */
    public void update(String newValue, ConfigValueType newType, int expectedVersion, Instant now) {
        if (this.version != expectedVersion) {
            throw new BusinessException(InfraErrors.CONFIG_VERSION_CONFLICT);
        }
        ConfigValueType targetType = Objects.requireNonNull(newType, "newType must not be null");
        validateValue(newValue, targetType);
        this.configValue = newValue;
        this.valueType = targetType;
        this.version = this.version + 1;
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void assertTenant(long expectedTenantId) {
        if (this.tenantId != expectedTenantId) {
            throw new BusinessException(InfraErrors.INFRA_TENANT_MISMATCH);
        }
    }

    private static void validateValue(String value, ConfigValueType type) {
        if (value == null) {
            return;
        }
        switch (type) {
            case INT -> {
                try {
                    Long.parseLong(value.trim());
                } catch (NumberFormatException ex) {
                    throw new BusinessException(InfraErrors.CONFIG_INVALID_VALUE, ex);
                }
            }
            case DECIMAL -> {
                try {
                    new BigDecimal(value.trim());
                } catch (NumberFormatException ex) {
                    throw new BusinessException(InfraErrors.CONFIG_INVALID_VALUE, ex);
                }
            }
            case BOOLEAN -> {
                String lower = value.trim().toLowerCase();
                if (!lower.equals("true") && !lower.equals("false")) {
                    throw new BusinessException(InfraErrors.CONFIG_INVALID_VALUE);
                }
            }
            case JSON -> {
                String trimmed = value.trim();
                boolean looksLikeJson = (trimmed.startsWith("{") && trimmed.endsWith("}"))
                        || (trimmed.startsWith("[") && trimmed.endsWith("]"));
                if (!looksLikeJson) {
                    throw new BusinessException(InfraErrors.CONFIG_INVALID_VALUE);
                }
            }
            case STRING -> {
                // Any string value is accepted.
            }
        }
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String configKey() { return configKey; }
    public String configValue() { return configValue; }
    public ConfigValueType valueType() { return valueType; }
    public String status() { return status; }
    public int version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
