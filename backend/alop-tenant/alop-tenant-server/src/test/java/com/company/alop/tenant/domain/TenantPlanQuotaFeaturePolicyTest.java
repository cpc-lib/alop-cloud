package com.company.alop.tenant.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.tenant.domain.feature.TenantFeatureEvaluator;
import com.company.alop.tenant.domain.feature.TenantFeatureFlag;
import com.company.alop.tenant.domain.model.TenantId;
import com.company.alop.tenant.domain.plan.TenantPackage;
import com.company.alop.tenant.domain.plan.TenantPackageStatus;
import com.company.alop.tenant.domain.quota.TenantQuota;
import com.company.alop.tenant.domain.quota.TenantQuotaPolicy;
import com.company.alop.tenant.domain.service.TenantPackageChangeService;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TenantPlanQuotaFeaturePolicyTest {

    @Test
    void packageLifecycleAndFeatureAvailabilityRequireBothCapabilityAndFlag() {
        TenantPackage pkg = new TenantPackage(10L, "PRO", "Pro Plan",
                TenantPackageStatus.DRAFT, Set.of("esign", "bi"),
                Map.of("rooms", 500L, "users", TenantQuota.UNLIMITED), 365, 0L);
        assertFalse(pkg.isActive());
        pkg.activate();
        assertTrue(pkg.isActive());
        assertEquals(1L, pkg.version());
        assertTrue(pkg.supportsFeature("esign"));
        assertFalse(pkg.supportsFeature("sso"));
        assertEquals(500L, pkg.quotaLimit("rooms").orElseThrow());

        Tenant active = Tenant.rehydrate(1L, "req-100001", "acme", "Acme", "ENTERPRISE",
                10L, TenantStatus.ACTIVE, 1L);
        TenantFeatureFlag enabledFlag = new TenantFeatureFlag(TenantId.of(1L), "esign", true, 0L);
        TenantFeatureFlag disabledFlag = new TenantFeatureFlag(TenantId.of(1L), "bi", false, 0L);
        TenantFeatureFlag unsupportedFlag = new TenantFeatureFlag(TenantId.of(1L), "sso", true, 0L);
        TenantFeatureFlag wrongTenantFlag = new TenantFeatureFlag(TenantId.of(2L), "esign", true, 0L);

        assertTrue(TenantFeatureEvaluator.isFeatureAvailable(active, pkg, enabledFlag));
        assertFalse(TenantFeatureEvaluator.isFeatureAvailable(active, pkg, disabledFlag));
        assertFalse(TenantFeatureEvaluator.isFeatureAvailable(active, pkg, unsupportedFlag));
        assertFalse(TenantFeatureEvaluator.isFeatureAvailable(active, pkg, wrongTenantFlag));

        enabledFlag.disable();
        assertEquals(1L, enabledFlag.version());
        assertFalse(TenantFeatureEvaluator.isFeatureAvailable(active, pkg, enabledFlag));
        enabledFlag.enable();
        assertEquals(2L, enabledFlag.version());

        Tenant suspended = Tenant.rehydrate(1L, "req-100001", "acme", "Acme", "ENTERPRISE",
                10L, TenantStatus.SUSPENDED, 2L);
        assertFalse(TenantFeatureEvaluator.isFeatureAvailable(suspended, pkg, enabledFlag));

        pkg.deprecate();
        assertFalse(pkg.isActive());
        assertFalse(TenantFeatureEvaluator.isFeatureAvailable(active, pkg, enabledFlag));
    }

    @Test
    void quotaConsumeReleaseShrinkAndUnlimitedRules() {
        TenantQuota quota = new TenantQuota(TenantId.of(1L), "rooms", 10L, 6L, 0L);
        quota.consume(4L);
        assertEquals(10L, quota.usedValue());
        assertEquals(0L, quota.remaining());
        assertEquals(1L, quota.version());
        assertThrows(IllegalStateException.class, () -> quota.consume(1L));

        quota.release(5L);
        assertEquals(5L, quota.usedValue());
        assertEquals(5L, quota.remaining());
        assertThrows(IllegalStateException.class, () -> quota.updateLimit(4L));

        quota.updateLimit(8L);
        assertEquals(8L, quota.limitValue());
        assertEquals(3L, quota.version());

        TenantQuota unlimited = new TenantQuota(TenantId.of(1L), "api_calls", TenantQuota.UNLIMITED, 1000L, 0L);
        assertTrue(unlimited.isUnlimited());
        assertTrue(TenantQuotaPolicy.canConsume(TenantQuota.UNLIMITED, 1000L, 99999L));
        unlimited.consume(500L);
        assertEquals(1500L, unlimited.usedValue());
        assertFalse(unlimited.isExceeded());
    }

    @Test
    void packageChangePlanComputesDiffAndBlocksDowngradeWhenOverQuota() {
        TenantPackageChangeService service = new TenantPackageChangeService();
        Tenant tenant = Tenant.rehydrate(1L, "req-100001", "acme", "Acme", "ENTERPRISE",
                10L, TenantStatus.ACTIVE, 1L);
        TenantPackage current = new TenantPackage(10L, "PRO", "Pro", TenantPackageStatus.ACTIVE,
                Set.of("esign", "bi"), Map.of("rooms", 500L), 365, 0L);
        TenantPackage upgraded = new TenantPackage(20L, "ENT", "Enterprise", TenantPackageStatus.ACTIVE,
                Set.of("esign", "sso"), Map.of("rooms", 1000L), 365, 0L);
        TenantPackage tooSmall = new TenantPackage(30L, "BASIC", "Basic", TenantPackageStatus.ACTIVE,
                Set.of("esign"), Map.of("rooms", 50L), 365, 0L);

        TenantQuota roomsQuota = new TenantQuota(TenantId.of(1L), "rooms", 500L, 120L, 0L);
        TenantPackageChangeService.PackageChangePlan plan =
                service.planChange(tenant, current, upgraded, List.of(roomsQuota));

        assertEquals(20L, plan.targetPackageId());
        assertEquals(Set.of("sso"), plan.featuresToGrant());
        assertEquals(Set.of("bi"), plan.featuresToRevoke());
        assertEquals(1000L, plan.quotaUpdates().get("rooms"));

        assertThrows(IllegalStateException.class,
                () -> service.planChange(tenant, current, tooSmall, List.of(roomsQuota)));

        TenantQuota crossTenantQuota = new TenantQuota(TenantId.of(99L), "rooms", 500L, 10L, 0L);
        assertThrows(IllegalArgumentException.class,
                () -> service.planChange(tenant, current, upgraded, List.of(crossTenantQuota)));
    }
}
