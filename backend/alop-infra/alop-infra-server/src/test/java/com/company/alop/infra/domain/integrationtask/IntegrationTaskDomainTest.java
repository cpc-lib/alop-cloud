package com.company.alop.infra.domain.integrationtask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.domain.policy.RetryBackoffPolicy;
import com.company.alop.infra.domain.service.IntegrationTaskDomainService;
import com.company.alop.infra.domain.specification.IntegrationTaskRetryableSpecification;
import com.company.alop.infra.domain.specification.TenantScopeSpecification;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class IntegrationTaskDomainTest {

    private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void enforcesStateMachineHappyPathAndInvalidTransitions() {
        RetryBackoffPolicy backoff = new RetryBackoffPolicy(Duration.ofSeconds(10), Duration.ofMinutes(2));
        IntegrationTask task = IntegrationTask.open(
                1L, 100L, "BILLING_SYNC", "BILL-001", 3, "TIMEOUT", "gateway timeout", 42L, T0);

        assertEquals(IntegrationTaskStatus.OPEN, task.status());
        assertEquals(0, task.version());
        assertTrue(IntegrationTaskRetryableSpecification.isEligibleForAutoRetry(task, T0));

        // Invalid from OPEN: cannot resolve or markManualRequired directly
        BusinessException resolveEx = assertThrows(BusinessException.class, () -> task.resolve("done", T0));
        assertEquals(InfraErrors.INTEGRATION_TASK_INVALID_TRANSITION.code(), resolveEx.error().code());
        BusinessException manualEx = assertThrows(BusinessException.class, () -> task.markManualRequired("E", "m", T0));
        assertEquals(InfraErrors.INTEGRATION_TASK_INVALID_TRANSITION.code(), manualEx.error().code());

        // OPEN -> RETRYING (backoff 10s for attempt 1)
        task.retry(backoff, T0);
        assertEquals(IntegrationTaskStatus.RETRYING, task.status());
        assertEquals(1, task.retryCount());
        assertEquals(1, task.version());
        assertEquals(T0.plusSeconds(10), task.nextRetryAt());
        assertFalse(IntegrationTaskRetryableSpecification.isEligibleForAutoRetry(task, T0));

        // Invalid from RETRYING: cannot retry again or cancelApproved directly
        assertThrows(BusinessException.class, () -> task.retry(backoff, T0.plusSeconds(10)));
        assertThrows(BusinessException.class, () -> task.cancelApproved("nope", T0.plusSeconds(10)));

        // RETRYING -> WAITING_MANUAL
        Instant t1 = T0.plusSeconds(15);
        task.markManualRequired("ERR_502", "upstream 502", t1);
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, task.status());
        assertNull(task.nextRetryAt());
        assertEquals("ERR_502", task.lastErrorCode());

        // WAITING_MANUAL -> RETRYING (backoff 20s for attempt 2)
        Instant t2 = T0.plusSeconds(20);
        task.retry(backoff, t2);
        assertEquals(IntegrationTaskStatus.RETRYING, task.status());
        assertEquals(2, task.retryCount());
        assertEquals(t2.plusSeconds(20), task.nextRetryAt());

        // RETRYING -> RESOLVED
        task.resolve("synced on retry", t2.plusSeconds(25));
        assertEquals(IntegrationTaskStatus.RESOLVED, task.status());
        assertEquals("synced on retry", task.resolutionNote());

        // Terminal state rejects all transitions
        assertThrows(BusinessException.class, () -> task.retry(backoff, t2.plusSeconds(30)));
        assertThrows(BusinessException.class, () -> task.resolve("again", t2.plusSeconds(30)));
        assertThrows(BusinessException.class, () -> task.cancelApproved("late", t2.plusSeconds(30)));
    }

    @Test
    void supportsCancelApprovedFromOpenAndWaitingManual() {
        IntegrationTask openTask = IntegrationTask.open(
                2L, 100L, "WEBHOOK", "WH-1", 2, "E1", "err", null, T0);
        openTask.cancelApproved("superseded", T0.plusSeconds(5));
        assertEquals(IntegrationTaskStatus.CANCELLED, openTask.status());

        IntegrationTask manualTask = new IntegrationTask(
                3L, 100L, "WEBHOOK", "WH-2", IntegrationTaskStatus.WAITING_MANUAL,
                2, 2, null, "E2", "err", 7L, null, 2, T0, T0);
        manualTask.cancelApproved("manual abort", T0.plusSeconds(5));
        assertEquals(IntegrationTaskStatus.CANCELLED, manualTask.status());
    }

    @Test
    void computesBoundedExponentialBackoffAndStopsWhenExhausted() {
        RetryBackoffPolicy policy = new RetryBackoffPolicy(Duration.ofSeconds(10), Duration.ofSeconds(50));
        assertEquals(Duration.ofSeconds(10), policy.computeDelay(1));
        assertEquals(Duration.ofSeconds(20), policy.computeDelay(2));
        assertEquals(Duration.ofSeconds(40), policy.computeDelay(3));
        assertEquals(Duration.ofSeconds(50), policy.computeDelay(4)); // capped at maxBackoff
        assertEquals(Duration.ofSeconds(50), policy.computeDelay(20));

        IntegrationTask exhausted = new IntegrationTask(
                4L, 100L, "SYNC", "REF-4", IntegrationTaskStatus.OPEN,
                3, 3, T0, "E", "exhausted", null, null, 3, T0, T0);
        IntegrationTaskDomainService service = new IntegrationTaskDomainService(policy);
        assertFalse(service.canAutoRetry(exhausted, T0));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.triggerRetry(exhausted, T0));
        assertEquals(InfraErrors.INTEGRATION_TASK_RETRY_EXHAUSTED.code(), ex.error().code());
    }

    @Test
    void enforcesTenantIsolation() {
        IntegrationTask task = IntegrationTask.open(
                5L, 10L, "SYNC", "REF-5", 3, null, null, null, T0);
        task.assertTenant(10L);
        BusinessException ex = assertThrows(BusinessException.class, () -> task.assertTenant(20L));
        assertEquals(InfraErrors.INFRA_TENANT_MISMATCH.code(), ex.error().code());
        assertTrue(TenantScopeSpecification.isSatisfiedBy(10L, 10L));
        assertFalse(TenantScopeSpecification.isSatisfiedBy(10L, 20L));
        assertThrows(BusinessException.class, () -> TenantScopeSpecification.assertMatches(10L, 20L));
    }
}
