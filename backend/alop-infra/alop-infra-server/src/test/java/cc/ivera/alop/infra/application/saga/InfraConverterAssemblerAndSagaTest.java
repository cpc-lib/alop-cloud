package cc.ivera.alop.infra.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.infra.api.dto.IntegrationTaskDto;
import cc.ivera.alop.infra.api.enums.AuditCategory;
import cc.ivera.alop.infra.api.enums.ConfigValueType;
import cc.ivera.alop.infra.api.enums.HealthStatus;
import cc.ivera.alop.infra.api.enums.IntegrationTaskStatus;
import cc.ivera.alop.infra.application.assembler.InfraDtoAssembler;
import cc.ivera.alop.infra.application.command.CreateIntegrationTaskCommand;
import cc.ivera.alop.infra.application.command.ResolveIntegrationTaskCommand;
import cc.ivera.alop.infra.application.command.RetryIntegrationTaskCommand;
import cc.ivera.alop.infra.domain.audit.AuditEntry;
import cc.ivera.alop.infra.domain.config.ConfigRecord;
import cc.ivera.alop.infra.domain.health.HealthSnapshot;
import cc.ivera.alop.infra.domain.integrationtask.IntegrationTask;
import cc.ivera.alop.infra.domain.jobmeta.JobMeta;
import cc.ivera.alop.infra.domain.policy.RetryBackoffPolicy;
import cc.ivera.alop.infra.domain.secretref.SecretRef;
import cc.ivera.alop.infra.domain.service.IntegrationTaskDomainService;
import cc.ivera.alop.infra.infrastructure.mq.RecordingInfraEventPublisher;
import cc.ivera.alop.infra.infrastructure.persistence.converter.InfraEntityConverter;
import cc.ivera.alop.infra.infrastructure.persistence.repository.InMemoryAuditLogRepository;
import cc.ivera.alop.infra.infrastructure.persistence.repository.InMemoryIntegrationTaskRepository;
import cc.ivera.alop.infra.infrastructure.persistence.repository.InMemoryJobMetaRepository;
import cc.ivera.alop.infra.interfaces.mq.IntegrationFailureEventListener;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class InfraConverterAssemblerAndSagaTest {

    private static final Instant T0 = Instant.parse("2026-06-01T03:00:00Z");

    @Test
    void runsRecoverySagaWithAuditEventsAndTenantIsolation() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:infra_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement();
             InputStream ddlIn = InfraConverterAssemblerAndSagaTest.class
                     .getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql")) {
            for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                String sql = raw.strip();
                if (!sql.isEmpty()) {
                    st.execute(sql);
                }
            }
        }
        InMemoryIntegrationTaskRepository taskRepo = new InMemoryIntegrationTaskRepository();
        InMemoryAuditLogRepository auditRepo = new InMemoryAuditLogRepository();
        RecordingInfraEventPublisher publisher = new RecordingInfraEventPublisher();
        AtomicLong ids = new AtomicLong(1000L);
        Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
        JdbcSagaStore sagaStore = new JdbcSagaStore(ids::incrementAndGet, clock);
        DurableSagaExecutor executor = new DurableSagaExecutor(
                sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);

        IntegrationRecoverySaga saga = new IntegrationRecoverySaga(
                taskRepo,
                auditRepo,
                new IntegrationTaskDomainService(RetryBackoffPolicy.defaultPolicy()),
                publisher,
                ids::incrementAndGet,
                clock,
                ds,
                sagaStore,
                executor);
        IntegrationFailureEventListener listener = new IntegrationFailureEventListener(saga);

        IntegrationTask created = listener.onFailure(new IntegrationFailureEventListener.FailedIntegrationMessage(
                10L, 50L, "PAYMENT_CALLBACK", "PAY-99", 3, "TIMEOUT", "read timeout", 77L, "trace-99"));
        assertEquals(IntegrationTaskStatus.OPEN, created.status());
        assertEquals(SagaStatus.COMPLETED,
                saga.findSaga(10L, IntegrationRecoverySaga.SAGA_TYPE_CREATE, "create:PAYMENT_CALLBACK:PAY-99:trace-99")
                        .orElseThrow().status());

        // Cross-tenant access blocked
        assertThrows(BusinessException.class,
                () -> saga.retryTask(new RetryIntegrationTaskCommand(20L, 50L, created.id(), 0, "trace-x")));

        IntegrationTask retrying = saga.retryTask(
                new RetryIntegrationTaskCommand(10L, 50L, created.id(), 0, "trace-r1"));
        assertEquals(IntegrationTaskStatus.RETRYING, retrying.status());
        assertEquals(1, retrying.version());

        IntegrationTask manual = saga.escalateToManual(
                10L, 50L, created.id(), 1, "DOWNSTREAM_500", "still failing", "trace-m1");
        assertEquals(IntegrationTaskStatus.WAITING_MANUAL, manual.status());
        assertEquals(2, manual.version());

        IntegrationTask resolved = saga.resolveTask(
                new ResolveIntegrationTaskCommand(10L, 50L, created.id(), "reconciled", 2, "trace-done"));
        assertEquals(IntegrationTaskStatus.RESOLVED, resolved.status());
        assertEquals(3, resolved.version());

        IntegrationTaskDto dto = InfraDtoAssembler.toDto(resolved);
        assertEquals("reconciled", dto.resolutionNote());
        assertEquals(4, auditRepo.listByTenant(10L, AuditCategory.INTEGRATION).size());
        assertEquals(0, auditRepo.listByTenant(20L, null).size());
        assertEquals(4, publisher.publishedEvents().size());

        // Crash on publish step -> SagaRecoveryJob skips persist+audit and finishes event publish
        AtomicInteger publishAttempts = new AtomicInteger();
        IntegrationRecoverySaga flakySaga = new IntegrationRecoverySaga(
                taskRepo,
                auditRepo,
                new IntegrationTaskDomainService(RetryBackoffPolicy.defaultPolicy()),
                evt -> {
                    if (publishAttempts.incrementAndGet() == 1) {
                        throw new IllegalStateException("MQ timeout");
                    }
                    publisher.publish(evt);
                },
                ids::incrementAndGet,
                clock,
                ds,
                sagaStore,
                executor);
        flakySaga.createTask(new CreateIntegrationTaskCommand(
                10L, 50L, "RECON_SYNC", "REC-42", 3, "ERR", "msg", 77L, "trace-flaky"));
        assertEquals(SagaStatus.RETRY_WAIT,
                flakySaga.findSaga(10L, IntegrationRecoverySaga.SAGA_TYPE_CREATE, "create:RECON_SYNC:REC-42:trace-flaky")
                        .orElseThrow().status());
        int auditsBeforeRecovery = auditRepo.listByTenant(10L, AuditCategory.INTEGRATION).size();
        try (Connection conn = ds.getConnection()) {
            SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
                    sagaStore,
                    new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
                            Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC)),
                    SagaRecoveryJob.registry(flakySaga.recoveryDefinitions().toArray(SagaDefinition[]::new)),
                    SagaAlertSink.noop(),
                    Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC),
                    60);
            assertEquals(1, recoveryJob.runOnce(conn, 10).driven());
        }
        assertEquals(auditsBeforeRecovery, auditRepo.listByTenant(10L, AuditCategory.INTEGRATION).size());
        assertEquals(5, publisher.publishedEvents().size());
        assertEquals(SagaStatus.COMPLETED,
                flakySaga.findSaga(10L, IntegrationRecoverySaga.SAGA_TYPE_CREATE, "create:RECON_SYNC:REC-42:trace-flaky")
                        .orElseThrow().status());
    }

    @Test
    void convertsEntitiesRoundTripAndEvaluatesHealthSnapshots() {
        IntegrationTask task = IntegrationTask.open(1L, 10L, "SYNC", "R-1", 3, "E", "m", 9L, T0);
        assertEquals(task.businessRef(), InfraEntityConverter.toDomain(InfraEntityConverter.toEntity(task)).businessRef());

        AuditEntry audit = AuditEntry.create(2L, 10L, 5L, AuditCategory.FINANCE, "POST", "BILL", "B-1", null, "ok", "t", true, T0);
        assertEquals(audit.immutable(), InfraEntityConverter.toDomain(InfraEntityConverter.toEntity(audit)).immutable());

        ConfigRecord cfg = ConfigRecord.create(3L, 10L, "k", "42", ConfigValueType.INT, T0);
        assertEquals("42", InfraEntityConverter.toDomain(InfraEntityConverter.toEntity(cfg)).configValue());

        SecretRef ref = SecretRef.register(4L, 10L, "s.key", "VAULT", "vault://kv/t10/s/v1", "s***1", T0);
        assertEquals("vault://kv/t10/s/v1", InfraEntityConverter.toDomain(InfraEntityConverter.toEntity(ref)).vaultPath());

        JobMeta job = JobMeta.register(5L, 10L, "cleanup", "0 0 * * *", "alop-infra", T0.plusSeconds(60), T0);
        assertEquals("cleanup", InfraEntityConverter.toDomain(InfraEntityConverter.toEntity(job)).jobName());

        InMemoryJobMetaRepository jobRepo = new InMemoryJobMetaRepository();
        jobRepo.save(job, null);
        assertTrue(jobRepo.findByName(10L, "cleanup").isPresent());
        assertTrue(jobRepo.findByName(20L, "cleanup").isEmpty());

        HealthSnapshot up = HealthSnapshot.evaluate(true, 3L, 120L, T0,
                List.of(new HealthSnapshot.ComponentCheck("db", true, 3L, "ok")));
        assertEquals(HealthStatus.UP, up.status());
        assertEquals(HealthStatus.UP, InfraDtoAssembler.toDto(up).status());

        HealthSnapshot degraded = HealthSnapshot.evaluate(true, 3L, 120L, T0,
                List.of(new HealthSnapshot.ComponentCheck("mq", false, 500L, "timeout")));
        assertEquals(HealthStatus.DEGRADED, degraded.status());

        HealthSnapshot down = HealthSnapshot.evaluate(false, 1000L, 120L, T0, List.of());
        assertEquals(HealthStatus.DOWN, down.status());
    }
}
