package com.company.alop.framework.test.support;

/**
 * Standard distinct tenant IDs and isolation assertions for multi-tenant tests.
 */
public final class TenantTestFixtures {

    public static final long TENANT_A_ID = 1001L;
    public static final long TENANT_B_ID = 2002L;

    private TenantTestFixtures() {
    }

    public static void assertIsolated(long expectedTenantId, long actualTenantId) {
        if (expectedTenantId <= 0 || actualTenantId <= 0) {
            throw new AssertionError("Tenant IDs must be positive: expected=" + expectedTenantId + ", actual=" + actualTenantId);
        }
        if (expectedTenantId != actualTenantId) {
            throw new AssertionError(
                    "Tenant isolation violation: expected tenant " + expectedTenantId + " but got " + actualTenantId
            );
        }
    }

    public static void assertDifferentTenants(long firstTenantId, long secondTenantId) {
        if (firstTenantId <= 0 || secondTenantId <= 0) {
            throw new AssertionError("Tenant IDs must be positive: first=" + firstTenantId + ", second=" + secondTenantId);
        }
        if (firstTenantId == secondTenantId) {
            throw new AssertionError("Expected distinct test tenants, but both were " + firstTenantId);
        }
    }
}
