package com.company.alop.framework.test.support;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TestSupportFixturesTest {

    @Test
    void testClockSupportIsFixedAndAdvanceableInUtc() {
        Instant base = Instant.parse("2026-01-01T00:00:00Z");
        TestClockSupport clock = TestClockSupport.fixed(base);

        assertEquals(ZoneOffset.UTC, clock.getZone());
        assertEquals(base, clock.instant());

        Instant advanced = clock.advance(Duration.ofMinutes(15));
        assertEquals(Instant.parse("2026-01-01T00:15:00Z"), advanced);
        assertEquals(advanced, clock.instant());

        Instant replaced = Instant.parse("2026-06-01T12:00:00Z");
        clock.setInstant(replaced);
        assertEquals(replaced, clock.instant());

        Clock shanghai = clock.withZone(ZoneId.of("Asia/Shanghai"));
        assertEquals(ZoneId.of("Asia/Shanghai"), shanghai.getZone());
        assertEquals(replaced, shanghai.instant());
    }

    @Test
    void testIdGeneratorIsDeterministicAndMonotonic() {
        TestIdGenerator generator = TestIdGenerator.startingAt(100L);

        assertEquals(100L, generator.peek());
        assertEquals(100L, generator.getAsLong());
        assertEquals(101L, generator.getAsLong());
        assertEquals(102L, generator.peek());

        generator.reset(500L);
        assertEquals(500L, generator.getAsLong());
        assertThrows(IllegalArgumentException.class, () -> TestIdGenerator.startingAt(0L));
    }

    @Test
    void tenantTestFixturesProvideDistinctTenantsAndIsolationAssertions() {
        TenantTestFixtures.assertDifferentTenants(TenantTestFixtures.TENANT_A_ID, TenantTestFixtures.TENANT_B_ID);
        TenantTestFixtures.assertIsolated(TenantTestFixtures.TENANT_A_ID, TenantTestFixtures.TENANT_A_ID);

        assertThrows(AssertionError.class,
                () -> TenantTestFixtures.assertIsolated(TenantTestFixtures.TENANT_A_ID, TenantTestFixtures.TENANT_B_ID));
        assertThrows(AssertionError.class,
                () -> TenantTestFixtures.assertIsolated(0L, TenantTestFixtures.TENANT_A_ID));
        assertThrows(AssertionError.class,
                () -> TenantTestFixtures.assertDifferentTenants(TenantTestFixtures.TENANT_A_ID, TenantTestFixtures.TENANT_A_ID));
    }
}
