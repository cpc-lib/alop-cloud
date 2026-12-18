package com.company.alop.tenant.application.service;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import com.company.alop.tenant.application.port.TenantLifecycleEventPublisher;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.application.port.TenantTerminationReadinessPort;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.domain.tenant.TenantTerminationReadiness;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantLifecycleEventPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantLifecycleRepository;
import com.company.alop.tenant.infrastructure.security.FailClosedTenantTerminationReadinessChecker;
import com.company.alop.tenant.provisioning.TenantProvisioningFixture;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantLifecycleServiceTest {
    private TenantProvisioningFixture f;
    private JdbcTenantLifecycleRepository repository;
    private JdbcTenantLifecycleEventPublisher publisher;
    private AtomicLong eventIds;

    @BeforeEach
    void setup() throws Exception {
        f = new TenantProvisioningFixture();
        f.sql("UPDATE tenant SET status='ACTIVE', version=1 WHERE id=42");
        repository = new JdbcTenantLifecycleRepository();
        eventIds = new AtomicLong(9000L);
        publisher = new JdbcTenantLifecycleEventPublisher(f.outboxStore, eventIds::incrementAndGet, f.provider);
    }

    @AfterEach
    void close() throws Exception {
        f.close();
    }

    @Test
    void executesFullOptimisticCasLifecycleAndPersistsUpdatedByAndOutboxEvents() throws Exception {
        TenantLifecycleService service = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(),
                repository,
                publisher,
                tenantId -> TenantTerminationReadiness.ready());

        TenantLifecycleResult suspended = service.suspend(42L, 7001L, "Compliance review", "trace-susp-1");
        assertEquals(42L, suspended.tenantId());
        assertEquals(TenantStatus.SUSPENDED, suspended.status());
        assertEquals(2L, suspended.version());
        assertEquals("SUSPENDED", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("2", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals("7001", f.value("SELECT updated_by FROM tenant WHERE id=42"));
        assertEquals(1, f.count("mq_outbox"));
        JsonNode suspEvt = latestOutboxPayload();
        assertEquals("tenant.tenant.suspended.v1", suspEvt.path("eventType").asText());
        assertEquals(2L, suspEvt.path("aggregateVersion").asLong());
        assertEquals("ACTIVE", suspEvt.path("data").path("previousStatus").asText());
        assertEquals("SUSPENDED", suspEvt.path("data").path("currentStatus").asText());
        assertEquals(7001L, suspEvt.path("data").path("actorUserId").asLong());
        assertEquals("Compliance review", suspEvt.path("data").path("reason").asText());

        TenantLifecycleResult resumed = service.resume(42L, 7002L, "Review passed", "trace-res-1");
        assertEquals(TenantStatus.ACTIVE, resumed.status());
        assertEquals(3L, resumed.version());
        assertEquals("7002", f.value("SELECT updated_by FROM tenant WHERE id=42"));
        JsonNode resEvt = latestOutboxPayload();
        assertEquals("tenant.tenant.resumed.v1", resEvt.path("eventType").asText());
        assertEquals("SUSPENDED", resEvt.path("data").path("previousStatus").asText());
        assertEquals("ACTIVE", resEvt.path("data").path("currentStatus").asText());

        TenantLifecycleResult terminating = service.requestTermination(42L, 7003L, "Offboarding", "trace-term-1");
        assertEquals(TenantStatus.TERMINATING, terminating.status());
        assertEquals(4L, terminating.version());
        JsonNode termReqEvt = latestOutboxPayload();
        assertEquals("tenant.tenant.terminating.v1", termReqEvt.path("eventType").asText());
        assertEquals("ACTIVE", termReqEvt.path("data").path("previousStatus").asText());
        assertEquals("TERMINATING", termReqEvt.path("data").path("currentStatus").asText());

        TenantLifecycleResult terminated = service.finalizeTermination(42L, 7004L, "Closures verified", "trace-fin-1");
        assertEquals(TenantStatus.TERMINATED, terminated.status());
        assertEquals(5L, terminated.version());
        assertEquals("TERMINATED", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals(4, f.count("mq_outbox"));
        JsonNode finEvt = latestOutboxPayload();
        assertEquals("tenant.tenant.terminated.v1", finEvt.path("eventType").asText());
        assertEquals("TERMINATING", finEvt.path("data").path("previousStatus").asText());
        assertEquals("TERMINATED", finEvt.path("data").path("currentStatus").asText());
    }

    private JsonNode latestOutboxPayload() throws Exception {
        JsonNode node = f.json.readTree(f.value("SELECT payload FROM mq_outbox ORDER BY id DESC LIMIT 1"));
        return node.isTextual() ? f.json.readTree(node.asText()) : node;
    }

    @Test
    void defaultFailClosedReadinessBlocksFinalizeTerminationAndRunsOutsideWriteTransaction() throws Exception {
        f.sql("UPDATE tenant SET status='TERMINATING', version=3 WHERE id=42");
        FailClosedTenantTerminationReadinessChecker failClosed = new FailClosedTenantTerminationReadinessChecker();
        TenantLifecycleService blockedService = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(), repository, publisher, failClosed);

        BusinessException blocked = assertThrows(BusinessException.class,
                () -> blockedService.finalizeTermination(42L, 7001L, "Attempt finalize", "trace-blk-1"));
        assertEquals(CommonErrors.TENANT_TERMINATION_BLOCKED, blocked.error());
        assertEquals("TERMINATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("3", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("mq_outbox"));

        // Verify readinessPort.check runs BEFORE any write transaction is opened.
        AtomicBoolean writeTxOpenedBeforeReadiness = new AtomicBoolean(false);
        AtomicBoolean readinessInvoked = new AtomicBoolean(false);
        TenantLifecycleRepository spyingRepo = new TenantLifecycleRepository() {
            @Override
            public Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException {
                assertTrue(connection.getAutoCommit(), "Phase 1 snapshot read must not hold a write transaction");
                return repository.findById(connection, tenantId);
            }

            @Override
            public void compareAndUpdateLifecycle(Connection connection, Tenant tenant,
                    TenantStatus expectedStatus, long expectedVersion, long updatedBy) throws SQLException {
                if (!readinessInvoked.get()) {
                    writeTxOpenedBeforeReadiness.set(true);
                }
                repository.compareAndUpdateLifecycle(connection, tenant, expectedStatus, expectedVersion, updatedBy);
            }
        };
        TenantTerminationReadinessPort spyingReadiness = tenantId -> {
            readinessInvoked.set(true);
            return TenantTerminationReadiness.ready();
        };
        TenantLifecycleService orderedService = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(), spyingRepo, publisher, spyingReadiness);
        orderedService.finalizeTermination(42L, 7001L, "Ordered check", "trace-ord-1");
        assertTrue(readinessInvoked.get());
        assertFalse(writeTxOpenedBeforeReadiness.get());
    }

    @Test
    void detectsOptimisticCasConflictBetweenReadAndWriteAndLeavesZeroOutboxRows() throws Exception {
        // Simulate a concurrent writer advancing version after Phase 1 read and before Phase 2 CAS UPDATE.
        TenantLifecycleRepository racyRepo = new TenantLifecycleRepository() {
            @Override
            public Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException {
                Optional<Tenant> snapshot = repository.findById(connection, tenantId);
                try (var st = connection.createStatement()) {
                    st.execute("UPDATE tenant SET status='SUSPENDED', version=2 WHERE id=42 AND version=1");
                }
                return snapshot;
            }

            @Override
            public void compareAndUpdateLifecycle(Connection connection, Tenant tenant,
                    TenantStatus expectedStatus, long expectedVersion, long updatedBy) throws SQLException {
                repository.compareAndUpdateLifecycle(connection, tenant, expectedStatus, expectedVersion, updatedBy);
            }
        };
        TenantLifecycleService service = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(), racyRepo, publisher, new FailClosedTenantTerminationReadinessChecker());

        BusinessException conflict = assertThrows(BusinessException.class,
                () -> service.suspend(42L, 7001L, "Concurrent suspend", "trace-race-1"));
        assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT, conflict.error());
        assertEquals("SUSPENDED", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("2", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void outboxFailureRollsBackTenantUpdateAtomically() throws Exception {
        TenantLifecycleEventPublisher failingPublisher = (conn, tenant, prev, actor, reason, traceId) -> {
            throw new SQLException("simulated outbox write failure");
        };
        TenantLifecycleService service = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(), repository, failingPublisher, new FailClosedTenantTerminationReadinessChecker());

        assertThrows(SQLException.class,
                () -> service.suspend(42L, 7001L, "Should roll back", "trace-rb-1"));
        assertEquals("ACTIVE", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("1", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void rejectsInvalidTransitionsMissingTenantAndMalformedArguments() throws Exception {
        TenantLifecycleService service = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(), repository, publisher, new FailClosedTenantTerminationReadinessChecker());

        BusinessException badState = assertThrows(BusinessException.class,
                () -> service.resume(42L, 7001L, "Already active", "trace-inv-1"));
        assertEquals(CommonErrors.TENANT_INVALID_STATE, badState.error());

        BusinessException notFound = assertThrows(BusinessException.class,
                () -> service.suspend(99999L, 7001L, "Missing tenant", "trace-nf-1"));
        assertEquals(TenantLifecycleErrors.TENANT_NOT_FOUND, notFound.error());

        BusinessException blankReason = assertThrows(BusinessException.class,
                () -> service.suspend(42L, 7001L, "   ", "trace-bad-1"));
        assertEquals(TenantCreateErrors.TENANT_INVALID_REQUEST, blankReason.error());

        BusinessException ctrlReason = assertThrows(BusinessException.class,
                () -> service.suspend(42L, 7001L, "bad\nreason", "trace-bad-2"));
        assertEquals(TenantCreateErrors.TENANT_INVALID_REQUEST, ctrlReason.error());

        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void lifecycleRepositoryContainsZeroSelectForUpdatePessimisticLocks() throws Exception {
        Path root = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
            root = root.getParent();
        }
        String repoSource = Files.readString(root.resolve(
                "backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/persistence/repository/JdbcTenantLifecycleRepository.java"));
        String upper = repoSource.toUpperCase();
        assertFalse(upper.contains("FOR UPDATE"), "Must not contain FOR UPDATE");
        assertFalse(upper.contains("LOCK IN SHARE MODE"), "Must not contain LOCK IN SHARE MODE");
    }
}
