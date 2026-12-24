package com.company.alop.integration.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.IntegrationTaskStatus;
import com.company.alop.integration.api.enums.ProviderStatus;
import com.company.alop.integration.api.enums.ProviderType;
import com.company.alop.integration.application.saga.IntegrationRecoverySaga;
import com.company.alop.integration.application.saga.IntegrationRecoverySaga.RecoveryAction;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.integrationtask.IntegrationTask;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.service.IntegrationDomainService;
import com.company.alop.integration.domain.specification.RetryEligibilitySpecification;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class IntegrationDomainStateMachineTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T00:01:00Z");
    private static final Instant T2 = Instant.parse("2026-12-01T00:02:00Z");
    private static final Instant T3 = Instant.parse("2026-12-01T00:03:00Z");

    @Test
    void integrationTaskFollowsStateMachineTransitionsAndRejectsInvalidOnes() {
        IntegrationTask task = IntegrationTask.open(1L, 100L, "OUTBOX_DELIVERY", "BILL", 55L, "evt-1", T0);
        assertEquals(IntegrationTaskStatus.OPEN, task.status());

        // OPEN cannot jump directly to RESOLVED or WAITING_MANUAL
        assertEquals(IntegrationErrorCodes.INVALID_TASK_STATE.code(),
                assertThrows(BusinessException.class, () -> task.resolve(9L, T1)).error().code());
        assertEquals(IntegrationErrorCodes.INVALID_TASK_STATE.code(),
                assertThrows(BusinessException.class, () -> task.markManualRequired("ERR", "msg", T1)).error().code());

        // OPEN -> RETRYING -> WAITING_MANUAL -> RETRYING -> RESOLVED
        task.retry(9L, T1);
        assertEquals(IntegrationTaskStatus.RETRYING, task.status());
        assertEquals(1, task.retryCount());

        // RETRYING cannot be cancelled directly
        assertThrows(BusinessException.class, () -> task.cancelApproved(9L, T2));

        task.markManualRequired("TIMEOUT", "upstream timed out", T2);
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, task.status());
        assertTrue(task.manualRequired());

        task.retry(10L, T2);
        assertEquals(IntegrationTaskStatus.RETRYING, task.status());
        assertEquals(2, task.retryCount());
        assertFalse(task.manualRequired());

        task.resolve(10L, T3);
        assertEquals(IntegrationTaskStatus.RESOLVED, task.status());

        // Terminal state rejects further transitions
        assertThrows(BusinessException.class, () -> task.retry(10L, T3));
        assertThrows(BusinessException.class, () -> task.cancelApproved(10L, T3));

        // OPEN -> CANCELLED allowed
        IntegrationTask cancelable = IntegrationTask.open(2L, 100L, "OUTBOX_DELIVERY", "BILL", 56L, "evt-2", T0);
        cancelable.cancelApproved(9L, T1);
        assertEquals(IntegrationTaskStatus.CANCELLED, cancelable.status());
    }

    @Test
    void providerRegistryEnforcesLifecycleAndValidUsableSameTenantCredential() {
        IntegrationDomainService domainService = new IntegrationDomainService();
        CredentialMetadata activeCred = CredentialMetadata.register(
                200L, 100L, "ALIPAY", "alipay-key", "vault://secret/alipay/prod",
                T0.plusSeconds(3600), T0);
        CredentialMetadata crossTenantCred = CredentialMetadata.register(
                200L, 999L, "ALIPAY", "alipay-key", "vault://secret/alipay/other",
                T0.plusSeconds(3600), T0);
        CredentialMetadata expiredCred = CredentialMetadata.register(
                200L, 100L, "ALIPAY", "alipay-key", "vault://secret/alipay/expired",
                T0.minusSeconds(10), T0);

        ExternalProvider provider = ExternalProvider.registerDraft(
                10L, 100L, "ALIPAY", "Alipay Gateway", ProviderType.PAYMENT,
                "https://api.example.com/alipay", 200L, T0);
        assertEquals(ProviderStatus.DRAFT, provider.status());

        // Cross-tenant credential rejected
        assertEquals(IntegrationErrorCodes.TENANT_SCOPE_MISMATCH.code(),
                assertThrows(BusinessException.class,
                        () -> domainService.activateProvider(provider, crossTenantCred, T1)).error().code());

        // Expired credential rejected
        assertEquals(IntegrationErrorCodes.PROVIDER_CREDENTIAL_INVALID.code(),
                assertThrows(BusinessException.class,
                        () -> domainService.activateProvider(provider, expiredCred, T1)).error().code());

        // DRAFT -> ACTIVE with valid credential
        domainService.activateProvider(provider, activeCred, T1);
        assertEquals(ProviderStatus.ACTIVE, provider.status());
        assertEquals(1, provider.version());

        // ACTIVE -> DEGRADED -> SUSPENDED -> ACTIVE -> RETIRED
        provider.markDegraded(T2);
        assertEquals(ProviderStatus.DEGRADED, provider.status());

        provider.suspend(T2);
        assertEquals(ProviderStatus.SUSPENDED, provider.status());

        // SUSPENDED cannot markDegraded
        assertThrows(BusinessException.class, () -> provider.markDegraded(T2));

        provider.activate(T3);
        assertEquals(ProviderStatus.ACTIVE, provider.status());

        provider.retire(T3);
        assertEquals(ProviderStatus.RETIRED, provider.status());
        assertThrows(BusinessException.class, () -> provider.activate(T3));
        assertThrows(BusinessException.class, () -> provider.updateEndpoint("https://new.example.com", "New", T3));
    }

    @Test
    void recoverySagaRetriesWithinLimitAndEscalatesWhenRetryingFails() {
        IntegrationRecoverySaga saga = new IntegrationRecoverySaga(new RetryEligibilitySpecification(2));
        IntegrationTask task = IntegrationTask.open(5L, 100L, "WEBHOOK_DELIVERY", "PAYMENT", 77L, "evt-5", T0);

        assertEquals(RecoveryAction.RETRIED, saga.handleFailure(task, 1L, "ERR_500", "temporary", T1));
        assertEquals(IntegrationTaskStatus.RETRYING, task.status());

        assertEquals(RecoveryAction.ESCALATED_TO_MANUAL, saga.handleFailure(task, 1L, "ERR_502", "still failing", T2));
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, task.status());

        assertEquals(RecoveryAction.RETRIED, saga.handleFailure(task, 1L, "ERR_502", "retry 2", T2));
        assertEquals(2, task.retryCount());

        assertEquals(RecoveryAction.ESCALATED_TO_MANUAL, saga.handleFailure(task, 1L, "ERR_503", "exhausted", T3));
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, task.status());

        // Retry limit reached -> no further automatic retry
        assertEquals(RecoveryAction.NO_ACTION, saga.handleFailure(task, 1L, "ERR_503", "exhausted", T3));
        assertEquals(2, task.retryCount());
    }
}
