package com.company.alop.framework.tenant;

/**
 * Fail-closed tenant validation helpers.
 * Rejects missing, non-positive, or cross-tenant identifiers immediately.
 */
public final class TenantGuard {

    private TenantGuard() {
    }

    public static long requireValidTenantId(long tenantId) {
        if (tenantId <= 0) {
            throw new SecurityException("Tenant ID must be positive");
        }
        return tenantId;
    }

    public static long requireValidTenantId(Long tenantId) {
        if (tenantId == null || tenantId <= 0) {
            throw new SecurityException("Tenant ID is required and must be positive");
        }
        return tenantId;
    }

    public static void requireSameTenant(long expectedTenantId, long actualTenantId) {
        requireValidTenantId(expectedTenantId);
        requireValidTenantId(actualTenantId);
        if (expectedTenantId != actualTenantId) {
            throw new SecurityException(
                    "Cross-tenant access denied: expected=" + expectedTenantId + ", actual=" + actualTenantId
            );
        }
    }

    public static boolean isSameTenant(Long expectedTenantId, Long actualTenantId) {
        return expectedTenantId != null
                && actualTenantId != null
                && expectedTenantId > 0
                && expectedTenantId.equals(actualTenantId);
    }
}
