package com.company.alop.framework.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TenantIsolationTest {

    @Test
    void tenantGuardValidatesIdsAndEnforcesSameTenant() {
        assertEquals(1L, TenantGuard.requireValidTenantId(1L));
        assertEquals(Long.MAX_VALUE, TenantGuard.requireValidTenantId(Long.MAX_VALUE));
        assertEquals(42L, TenantGuard.requireValidTenantId(Long.valueOf(42L)));

        assertThrows(SecurityException.class, () -> TenantGuard.requireValidTenantId(0L));
        assertThrows(SecurityException.class, () -> TenantGuard.requireValidTenantId(-10L));
        assertThrows(SecurityException.class, () -> TenantGuard.requireValidTenantId(null));
        assertThrows(SecurityException.class, () -> TenantGuard.requireValidTenantId(Long.valueOf(0L)));

        TenantGuard.requireSameTenant(7L, 7L);
        assertThrows(SecurityException.class, () -> TenantGuard.requireSameTenant(7L, 8L));
        assertThrows(SecurityException.class, () -> TenantGuard.requireSameTenant(0L, 0L));
        assertThrows(SecurityException.class, () -> TenantGuard.requireSameTenant(7L, -1L));

        assertTrue(TenantGuard.isSameTenant(5L, 5L));
        assertFalse(TenantGuard.isSameTenant(5L, 6L));
        assertFalse(TenantGuard.isSameTenant(null, 5L));
        assertFalse(TenantGuard.isSameTenant(5L, null));
        assertFalse(TenantGuard.isSameTenant(0L, 0L));
        assertFalse(TenantGuard.isSameTenant(-1L, -1L));
    }

    @Test
    void tenantNamespaceBuildsDistinctCanonicalPrefixes() {
        assertEquals("alop:t:10:session:abc", TenantNamespace.redisKey(10L, " session ", " abc "));
        assertNotEquals(TenantNamespace.redisKey(10L, "k"), TenantNamespace.redisKey(11L, "k"));

        assertEquals("t.10.billing.bill-issued", TenantNamespace.mqRoutingKey(10L, " billing ", " bill-issued "));
        assertEquals("alop-t-10-rooms", TenantNamespace.esIndex(10L, " rooms "));
        assertEquals("tenant-10/contracts/2026", TenantNamespace.minioPrefix(10L, " contracts ", " 2026 "));
    }

    @Test
    void tenantNamespaceRejectsInvalidTenantAndSegments() {
        assertThrows(SecurityException.class, () -> TenantNamespace.redisKey(0L, "a"));
        assertThrows(SecurityException.class, () -> TenantNamespace.mqRoutingKey(-1L, "d", "e"));
        assertThrows(SecurityException.class, () -> TenantNamespace.esIndex(0L, "idx"));
        assertThrows(SecurityException.class, () -> TenantNamespace.minioPrefix(-2L, "bucket"));

        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.redisKey(1L));
        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.redisKey(1L, (String[]) null));
        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.redisKey(1L, "ok", " "));
        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.mqRoutingKey(1L, " ", "event"));
        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.mqRoutingKey(1L, "domain", null));
        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.esIndex(1L, ""));
        assertThrows(IllegalArgumentException.class, () -> TenantNamespace.minioPrefix(1L));
    }
}
