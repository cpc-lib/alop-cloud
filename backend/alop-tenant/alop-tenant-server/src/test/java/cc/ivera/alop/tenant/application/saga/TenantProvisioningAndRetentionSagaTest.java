package cc.ivera.alop.tenant.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.tenant.domain.model.SupportSession;
import cc.ivera.alop.tenant.domain.model.TenantId;
import cc.ivera.alop.tenant.domain.policy.TenantAdmissionPolicy;
import cc.ivera.alop.tenant.domain.policy.TenantIsolationPolicy;
import cc.ivera.alop.tenant.domain.provisioning.TenantProvisioningPlan;
import cc.ivera.alop.tenant.domain.provisioning.TenantProvisioningStep;
import cc.ivera.alop.tenant.domain.retention.TenantRetentionPolicy;
import cc.ivera.alop.tenant.domain.specification.ActiveTenantSpecification;
import cc.ivera.alop.tenant.domain.specification.TerminationEligibleSpecification;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import cc.ivera.alop.tenant.domain.tenant.TenantTerminationReadiness;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantProvisioningAndRetentionSagaTest {

    private static final Instant T0 = Instant.parse("2026-12-29T08:00:00Z");

    private JdbcDataSource dataSource;
    private final AtomicLong ids = new AtomicLong(10000L);
    private JdbcSagaStore sagaStore;
    private List<String> alerts;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:tenant_saga_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (InputStream in = getClass().getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql");
             Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                String sql = raw.strip();
                if (!sql.isEmpty()) {
                    st.execute(sql);
                }
            }
        }
        sagaStore = new JdbcSagaStore(ids::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));
        alerts = new ArrayList<>();
    }

    private DurableSagaExecutor executorAt(Instant at, SagaRetryPolicy retryPolicy) {
        SagaAlertSink sink = (saga, reason) -> alerts.add(saga.sagaKey() + ":" + reason);
        return new DurableSagaExecutor(sagaStore, retryPolicy, sink, Clock.fixed(at, ZoneOffset.UTC));
    }

    @Test
    void provisioningSagaEnforcesPrerequisitesPersistsStepsAndResumesAfterCrash() {
        Tenant tenant = Tenant.creating(10L, "req-300001", "beta", "Beta Corp", "STANDARD", 1L);
        TenantProvisioningSaga worker1 = new TenantProvisioningSaga(
                TenantId.of(10L), "req-300001", dataSource, sagaStore,
                executorAt(T0, SagaRetryPolicy.defaults()));

        assertThrows(IllegalStateException.class, () -> worker1.completeActivation(tenant));

        worker1.completeBaselineStep(TenantProvisioningStep.QUOTA_INIT);
        worker1.completeBaselineStep(TenantProvisioningStep.QUOTA_INIT); // idempotent replay
        worker1.completeBaselineStep(TenantProvisioningStep.FEATURE_INIT);

        // Simulate JVM crash: brand-new saga instance reloads persisted steps from DB.
        TenantProvisioningSaga worker2 = new TenantProvisioningSaga(
                TenantId.of(10L), "req-300001", dataSource, sagaStore,
                executorAt(T0.plusSeconds(10), SagaRetryPolicy.defaults()));
        assertEquals(TenantProvisioningPlan.StepState.COMPLETED,
                worker2.plan().stateOf(TenantProvisioningStep.QUOTA_INIT));
        assertEquals(TenantProvisioningPlan.StepState.COMPLETED,
                worker2.plan().stateOf(TenantProvisioningStep.FEATURE_INIT));

        worker2.completeBaselineStep(TenantProvisioningStep.ROUTE_INIT);
        worker2.completeBaselineStep(TenantProvisioningStep.BRANDING_INIT);
        worker2.completeActivation(tenant);

        assertEquals(TenantStatus.ACTIVE, tenant.status());
        assertTrue(worker2.plan().isComplete());
        assertFalse(worker2.plan().hasFailure());
        assertEquals(SagaStatus.COMPLETED, worker2.findSaga().orElseThrow().status());
    }

    @Test
    void provisioningSagaSupportsCrashResumeUnknownParkCompensationAndLeaseExclusion() throws Exception {
        // 1. Crash resume via SagaRecoveryJob skipping already SUCCEEDED steps.
        List<TenantProvisioningStep> executed = new ArrayList<>();
        AtomicInteger routeAttempts = new AtomicInteger();
        TenantProvisioningSaga.StepExecutor flakyExecutor = (step, ctx) -> {
            executed.add(step);
            if (step == TenantProvisioningStep.ROUTE_INIT && routeAttempts.incrementAndGet() == 1) {
                return SagaStepResult.retryableFailure("route table temporarily unavailable");
            }
            return SagaStepResult.completed();
        };

        TenantProvisioningSaga prov1 = new TenantProvisioningSaga(
                TenantId.of(20L), "req-resume", dataSource, sagaStore,
                executorAt(T0, new SagaRetryPolicy(10, 3)));
        SagaInstance waiting = prov1.execute(flakyExecutor, null);
        assertEquals(SagaStatus.RETRY_WAIT, waiting.status());
        assertEquals(List.of(
                TenantProvisioningStep.QUOTA_INIT,
                TenantProvisioningStep.FEATURE_INIT,
                TenantProvisioningStep.ROUTE_INIT), executed);

        // Lease mutual exclusion before recovery.
        try (Connection conn = dataSource.getConnection()) {
            assertEquals(1, sagaStore.claimDue(conn, "worker-a", T0.plusSeconds(20), T0.plusSeconds(80), 10).size());
            assertTrue(sagaStore.claimDue(conn, "worker-b", T0.plusSeconds(30), T0.plusSeconds(90), 10).isEmpty());

            // After lease expiry, recovery job finishes without re-running QUOTA_INIT / FEATURE_INIT.
            SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
                    sagaStore,
                    executorAt(T0.plusSeconds(95), new SagaRetryPolicy(10, 3)),
                    SagaRecoveryJob.registry(TenantProvisioningSaga.recoveryDefinition(flakyExecutor, null)),
                    SagaAlertSink.noop(),
                    Clock.fixed(T0.plusSeconds(95), ZoneOffset.UTC),
                    60);
            SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
            assertEquals(1, outcome.claimed());
            assertEquals(1, outcome.driven());
        }
        assertEquals(List.of(
                TenantProvisioningStep.QUOTA_INIT,
                TenantProvisioningStep.FEATURE_INIT,
                TenantProvisioningStep.ROUTE_INIT,
                TenantProvisioningStep.ROUTE_INIT,
                TenantProvisioningStep.BRANDING_INIT,
                TenantProvisioningStep.ACTIVATE_TENANT), executed);
        assertEquals(SagaStatus.COMPLETED, prov1.findSaga().orElseThrow().status());

        // 2. UNKNOWN parks in MANUAL_INTERVENTION + alert with zero blind retries.
        AtomicInteger unknownCalls = new AtomicInteger();
        TenantProvisioningSaga unknownSaga = new TenantProvisioningSaga(
                TenantId.of(21L), "req-unknown", dataSource, sagaStore,
                executorAt(T0, new SagaRetryPolicy(5, 3)));
        SagaInstance parked = unknownSaga.execute((step, ctx) -> {
            if (step == TenantProvisioningStep.FEATURE_INIT) {
                unknownCalls.incrementAndGet();
                return SagaStepResult.unknown("iam feature sync state unobservable");
            }
            return SagaStepResult.completed();
        }, null);
        assertEquals(SagaStatus.MANUAL_INTERVENTION, parked.status());
        assertEquals(1, unknownCalls.get());
        assertEquals(1, alerts.size());

        // 3. Reverse compensation succeeds, and compensation failure parks in MANUAL_INTERVENTION.
        List<TenantProvisioningStep> rolledBack = new ArrayList<>();
        TenantProvisioningSaga compSaga = new TenantProvisioningSaga(
                TenantId.of(22L), "req-comp", dataSource, sagaStore,
                executorAt(T0, SagaRetryPolicy.defaults()));
        SagaInstance compensated = compSaga.execute(
                (step, ctx) -> step == TenantProvisioningStep.ROUTE_INIT
                        ? SagaStepResult.compensate("ROUTE_CONFLICT")
                        : SagaStepResult.completed(),
                (step, ctx) -> rolledBack.add(step));
        assertEquals(SagaStatus.COMPENSATED, compensated.status());
        assertEquals(List.of(
                TenantProvisioningStep.FEATURE_INIT,
                TenantProvisioningStep.QUOTA_INIT), rolledBack);

        TenantProvisioningSaga compFailSaga = new TenantProvisioningSaga(
                TenantId.of(23L), "req-comp-fail", dataSource, sagaStore,
                executorAt(T0, SagaRetryPolicy.defaults()));
        SagaInstance compParked = compFailSaga.execute(
                (step, ctx) -> step == TenantProvisioningStep.FEATURE_INIT
                        ? SagaStepResult.compensate("FEATURE_CONFLICT")
                        : SagaStepResult.completed(),
                (step, ctx) -> {
                    throw new IllegalStateException("cleanup rejected");
                });
        assertEquals(SagaStatus.MANUAL_INTERVENTION, compParked.status());
        assertEquals(2, alerts.size());
    }

    @Test
    void retentionSagaBlocksOnSettlementLegalHoldExportOrRetentionWindowAndRecovers() throws Exception {
        TenantRetentionSaga saga = new TenantRetentionSaga(
                dataSource, sagaStore, executorAt(T0, new SagaRetryPolicy(10, 3)));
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
        // Blocked first call persists RETRY_WAIT and rejects termination fail-closed.
        assertThrows(BusinessException.class, () -> saga.finalizeIfReady(
                tenant, policy, requestedAt, false, TenantTerminationReadiness.ready(), eligibleTime));
        assertEquals(SagaStatus.RETRY_WAIT, saga.findSaga(11L).orElseThrow().status());
        assertEquals(TenantStatus.TERMINATING, tenant.status());

        // Ready second call completes durable saga and transitions tenant to TERMINATED.
        SagaInstance completed = saga.finalizeIfReady(
                tenant, policy, requestedAt, true, TenantTerminationReadiness.ready(), eligibleTime);
        assertEquals(SagaStatus.COMPLETED, completed.status());
        assertEquals(TenantStatus.TERMINATED, tenant.status());

        // Indeterminate readiness parks in MANUAL_INTERVENTION without terminating.
        SagaInstance unknownRetention = saga.advanceClosure(
                12L,
                new TenantRetentionSaga.RetentionPayload(12L, requestedAt.toString(), 30, true, false, true),
                ctx -> SagaStepResult.unknown("finance readiness endpoint timed out"),
                ctx -> SagaStepResult.completed());
        assertEquals(SagaStatus.MANUAL_INTERVENTION, unknownRetention.status());
        assertEquals(1, alerts.size());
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
