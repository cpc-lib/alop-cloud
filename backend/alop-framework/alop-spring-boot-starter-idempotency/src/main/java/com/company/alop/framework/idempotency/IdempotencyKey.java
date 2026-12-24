package com.company.alop.framework.idempotency;

/**
 * Tenant-scoped canonical idempotency key.
 */
public record IdempotencyKey(long tenantId, String scope, String key) {

    public IdempotencyKey {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        scope = requireNonBlank(scope, "scope");
        key = requireNonBlank(key, "key");
    }

    public String canonical() {
        return "tenant:" + tenantId + ":" + scope + ":" + key;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
