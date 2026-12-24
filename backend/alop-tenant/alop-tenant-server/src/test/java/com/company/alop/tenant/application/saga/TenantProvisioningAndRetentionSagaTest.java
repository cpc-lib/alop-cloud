package com.company.alop.tenant.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tenant.domain.model.SupportSession;
import com.company.alop.tenant.domain.model.TenantId;
import com.company.alop.tenant.domain.policy.TenantAdmissionPolicy;
import com.company.alop.tenant.domain.policy.TenantIsolationPolicy;
import com.company.alop.tenant.domain.provisioning.TenantProvisioningPlan;
import com.company.alop.tenant.domain.provisioning.TenantProvisioningStep;
import com.company.alop.tenant.domain.retention.TenantRetentionPolicy;
import com.company.alop.tenant.domain.specification.ActiveTenantSpecification;
import com.company.alop.tenant.domain.specification.TerminationEligibleSpecification;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.domain.tenant.TenantTerminationReadiness;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TenantProvisioningAndRetentionSagaTest {

    @Test
    void provisioningSagaEnforcesPrerequisitesAndSupportsIdempotentReplay() {
        Tenant tenant = Tenant.creating(10L, "req-300001", "beta", "Beta Corp", "STANDARD", 1L);
        TenantProvisioningSaga saga = new TenantProvisioningSaga(TenantId.of(10L), "req-300001");

        assertThrows(IllegalStateException.class, () -> saga.completeActivation(tenant));

        saga.completeBaselineStep(TenantProvisioningStep.QUOTA_INIT);
        saga.completeBaselineStep(TenantProvisioningStep.QUOTA_INIT); // idempotent replay
        saga.completeBaselineStep(TenantProvisioningStep.FEATURE_INIT);
        saga.completeBaselineStep(TenantProvisioningStep.ROUTE_INIT);
        saga.completeBaselineStep(TenantProvisioningStep.BRANDING_INIT);
        saga.completeActivation(tenant);

        assertEquals(TenantStatus.ACTIVE, tenant.status());
        assertTrue(saga.plan().isComplete());
        assertFalse(saga.plan().hasFailure());
        assertEquals(TenantProvisioningPlan.StepState.COMPLETED,
                saga.plan().stateOf(TenantProvisioningStep.ACTIVATE_TENANT));
    }

    @Test
    void retentionSagaBlocksOnSettlementLegalHoldExportOrRetentionWindow() {
        TenantRetentionSaga saga = new TenantRetentionSaga();
        TenantRetentionPolicy policy = TenantRetentionPolicy.standard(); // 30d, export required
        Instant requestedAt = Instant.parse("2026-11-01T00:00:00Z");
        Instant tooSoon = requestedAt.plus(10, ChronoUnit.DAYS);
        Instant eligibleTime = requestedAt.plus(31, ChronoUnit.DAYS);

        assertEquals("IN_FLIGHT_SETTLEMENT_PENDING",
                saga.evaluateClosure(policy, requestedAt, true,
                        TenantTerminationReadiness.blocked(), eligibleTime).blockingReason());

        assertEquals("LEGAL_HOLD_ACTIVE",
                saga.evaluateClosure(new TenantRetentionPolicy(30, true, true), requestedAt, true,
                        TenantTerminationReadiness.ready(), eligibleTime).blockingReason());

        assertEquals("EXPORT_NOT_COMPLETED",
                saga.evaluateClosure(policy, requestedAt, false,
                        TenantTerminationReadiness.ready(), eligibleTime).blockingReason());

        assertEquals("RETENTION_WINDOW_OPEN",
                saga.evaluateClosure(policy, requestedAt, true,
                        TenantTerminationReadiness.ready(), tooSoon).blockingReason());

        Tenant tenant = Tenant.rehydrate(11L, "req-300002", "gamma", "Gamma", "STANDARD", 1L,
                TenantStatus.TERMINATING, 3L);
        saga.finalizeIfReady(tenant, policy, requestedAt, true,
                TenantTerminationReadiness.ready(), eligibleTime);
        assertEquals(TenantStatus.TERMINATED, tenant.status());
    }

    @Test
    void admissionAndIsolationAndSpecificationPoliciesWorkTogether() {
        TenantAdmissionPolicy admissionPolicy = new TenantAdmissionPolicy();
        Tenant active = Tenant.rehydrate(1L, "req-300003", "a", "A", "STANDARD", 1L,
                TenantStatus.ACTIVE, 1L);
        Tenant suspended = Tenant.rehydrate(2L, "req-300004", "b", "B", "STANDARD", 1L,
                TenantStatus.SUSPENDED, 2L);
        Tenant terminated = Tenant.rehydrate(3L, "req-300005", "c", "C", "STANDARD", 1L,
                TenantStatus.TERMINATED, 3L);

        assertTrue(admissionPolicy.allowsAccess(active, "/api/v1/rooms"));
        assertFalse(admissionPolicy.allowsAccess(suspended, "/api/v1/rooms"));
        assertTrue(admissionPolicy.allowsAccess(suspended, "/api/callback/payment"));
        assertFalse(admissionPolicy.allowsAccess(terminated, "/api/callback/payment"));

        assertTrue(ActiveTenantSpecification.INSTANCE.isSatisfiedBy(active));
        assertTrue(TerminationEligibleSpecification.INSTANCE.isSatisfiedBy(suspended));
        assertFalse(TerminationEligibleSpecification.INSTANCE.isSatisfiedBy(terminated));
        assertTrue(ActiveTenantSpecification.INSTANCE.negate().isSatisfiedBy(suspended));

        TenantIsolationPolicy.assertSameTenant(1L, 1L);
        assertThrows(BusinessException.class, () -> TenantIsolationPolicy.assertSameTenant(1L, 2L));

        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        SupportSession session = new SupportSession(100L, 900L, TenantId.of(2L),
                "Incident investigation", Set.of("tenant:read"),
                now.minusSeconds(60), now.plusSeconds(600),
                SupportSession.Status.ACTIVE, now.minusSeconds(60));
        assertTrue(TenantIsolationPolicy.canAccess(999L, 2L, session, "tenant:read", now));
        assertFalse(TenantIsolationPolicy.canAccess(999L, 2L, session, "tenant:write", now));
        assertFalse(TenantIsolationPolicy.canAccess(999L, 1L, session, "tenant:read", now));
    }
}
