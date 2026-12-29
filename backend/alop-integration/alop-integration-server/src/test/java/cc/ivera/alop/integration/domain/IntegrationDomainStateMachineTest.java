package cc.ivera.alop.integration.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.integration.api.enums.IntegrationTaskStatus;
import cc.ivera.alop.integration.api.enums.ProviderStatus;
import cc.ivera.alop.integration.api.enums.ProviderType;
import cc.ivera.alop.integration.application.saga.IntegrationRecoverySaga;
import cc.ivera.alop.integration.application.saga.IntegrationRecoverySaga.RecoveryAction;
import cc.ivera.alop.integration.domain.credentialmetadata.CredentialMetadata;
import cc.ivera.alop.integration.domain.integrationtask.IntegrationTask;
import cc.ivera.alop.integration.domain.model.IntegrationErrorCodes;
import cc.ivera.alop.integration.domain.provider.ExternalProvider;
import cc.ivera.alop.integration.domain.service.IntegrationDomainService;
import cc.ivera.alop.integration.domain.specification.RetryEligibilitySpecification;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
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
    void recoverySagaRetriesWithinLimitAndEscalatesWhenRetryingFails() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:int_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement();
             InputStream ddlIn = IntegrationDomainStateMachineTest.class
                     .getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql")) {
            for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                String sql = raw.strip();
                if (!sql.isEmpty()) {
                    st.execute(sql);
                }
            }
        }
        Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
        JdbcSagaStore sagaStore = new JdbcSagaStore(new AtomicLong(8500L)::incrementAndGet, clock);
        List<String> alerts = new ArrayList<>();
        DurableSagaExecutor executor = new DurableSagaExecutor(
                sagaStore, new SagaRetryPolicy(10, 3), (saga, reason) -> alerts.add(reason), clock);

        IntegrationRecoverySaga saga = new IntegrationRecoverySaga(
                new RetryEligibilitySpecification(2), ds, sagaStore, executor);
        IntegrationTask task = IntegrationTask.open(5L, 100L, "WEBHOOK_DELIVERY", "PAYMENT", 77L, "evt-5", T0);

        assertEquals(RecoveryAction.RETRIED, saga.handleFailure(task, 1L, "ERR_500", "temporary", T1));
        assertEquals(IntegrationTaskStatus.RETRYING, task.status());
        assertEquals(SagaStatus.COMPLETED,
                saga.findSaga(100L, 5L, IntegrationTaskStatus.OPEN, 0).orElseThrow().status());

        assertEquals(RecoveryAction.ESCALATED_TO_MANUAL, saga.handleFailure(task, 1L, "ERR_502", "still failing", T2));
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, task.status());
        assertEquals(SagaStatus.MANUAL_INTERVENTION,
                saga.findSaga(100L, 5L, IntegrationTaskStatus.RETRYING, 1).orElseThrow().status());
        assertEquals(1, alerts.size());

        assertEquals(RecoveryAction.RETRIED, saga.handleFailure(task, 1L, "ERR_502", "retry 2", T2));
        assertEquals(2, task.retryCount());

        assertEquals(RecoveryAction.ESCALATED_TO_MANUAL, saga.handleFailure(task, 1L, "ERR_503", "exhausted", T3));
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, task.status());
        assertEquals(SagaStatus.MANUAL_INTERVENTION,
                saga.findSaga(100L, 5L, IntegrationTaskStatus.RETRYING, 2).orElseThrow().status());
        assertEquals(2, alerts.size());

        // Retry limit reached -> no further automatic retry
        assertEquals(RecoveryAction.NO_ACTION, saga.handleFailure(task, 1L, "ERR_503", "exhausted", T3));
        assertEquals(2, task.retryCount());
    }
}
