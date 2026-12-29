package cc.ivera.alop.operations.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.operations.api.enums.HandoverType;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderStatus;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import cc.ivera.alop.operations.application.command.OperationsCommandHandler;
import cc.ivera.alop.operations.application.command.OperationsCommands;
import cc.ivera.alop.operations.application.query.OperationsQueries;
import cc.ivera.alop.operations.application.query.OperationsQueryHandler;
import cc.ivera.alop.operations.application.saga.RenovationConflictSagaCoordinator;
import cc.ivera.alop.operations.application.saga.ScheduleBlockPort;
import cc.ivera.alop.operations.domain.event.DomainEvent;
import cc.ivera.alop.operations.domain.service.OperationsDomainService;
import cc.ivera.alop.operations.support.InMemoryOperationsRepository;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OperationsApplicationTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private record Fixture(
      InMemoryOperationsRepository repo,
      OperationsCommandHandler commands,
      OperationsQueryHandler queries,
      List<DomainEvent> events) {}

  private Fixture fixture() {
    InMemoryOperationsRepository repo = new InMemoryOperationsRepository();
    List<DomainEvent> events = new ArrayList<>();
    AtomicLong ids = new AtomicLong(1000L);
    OperationsDomainService domain = new OperationsDomainService();
    OperationsCommandHandler commands = new OperationsCommandHandler(
        domain, repo, repo, repo, repo, repo, repo, events::addAll,
        ids::incrementAndGet, CLOCK);
    OperationsQueryHandler queries = new OperationsQueryHandler(
        repo, repo, repo, repo, repo, repo, CLOCK);
    return new Fixture(repo, commands, queries, events);
  }

  private static ScheduleBlockPort portOf(ScheduleBlockPort.Outcome outcome) {
    return new ScheduleBlockPort() {
      @Override
      public Outcome block(long tenantId, long resourceUnitId, long sourceId, String sourceType) {
        return outcome;
      }

      @Override
      public Outcome release(long tenantId, long resourceUnitId, long sourceId) {
        return outcome;
      }
    };
  }

  @Test
  void workOrderLifecycleIsTenantIsolatedAndIdempotentByExternalTicket() {
    Fixture f = fixture();
    var created = f.commands().createWorkOrder(new OperationsCommands.CreateWorkOrderCommand(
        10L, "WO-001", WorkOrderType.REPAIR, 900L, 300L, 200L, "EXT-1",
        WorkOrderPriority.HIGH, null, "AC leak", 7L));
    assertEquals(WorkOrderStatus.OPEN, created.status());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("operations.work-order.created.v1")));
    assertThrows(BusinessException.class, () -> f.commands().createWorkOrder(
        new OperationsCommands.CreateWorkOrderCommand(10L, "WO-002", WorkOrderType.REPAIR,
            900L, 300L, 200L, "EXT-1", WorkOrderPriority.HIGH, null, "dup", 7L)));

    // Tenant B cannot see or mutate tenant A data.
    assertTrue(f.queries().getWorkOrder(new OperationsQueries.GetWorkOrderQuery(20L, created.id())).isEmpty());
    assertThrows(BusinessException.class, () -> f.commands().assignWorkOrder(
        new OperationsCommands.AssignWorkOrderCommand(20L, created.id(), 42L, 7L)));
    assertEquals(0, f.queries().listOpenWorkOrders(new OperationsQueries.ListOpenWorkOrdersQuery(20L)).size());

    var assigned = f.commands().assignWorkOrder(
        new OperationsCommands.AssignWorkOrderCommand(10L, created.id(), 42L, 7L));
    assertEquals(WorkOrderStatus.ASSIGNED, assigned.status());
    assertEquals(42L, assigned.assigneeId());
    f.commands().transitionWorkOrder(new OperationsCommands.TransitionWorkOrderCommand(
        10L, created.id(), "start", 7L));
    f.commands().transitionWorkOrder(new OperationsCommands.TransitionWorkOrderCommand(
        10L, created.id(), "submitVerification", 7L));
    f.commands().transitionWorkOrder(new OperationsCommands.TransitionWorkOrderCommand(
        10L, created.id(), "verify", 7L));
    var closed = f.commands().transitionWorkOrder(new OperationsCommands.TransitionWorkOrderCommand(
        10L, created.id(), "close", 7L));
    assertEquals(WorkOrderStatus.CLOSED, closed.status());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("operations.work-order.closed.v1")));
    assertEquals(6, f.repo().findLogs(10L, created.id()).size());
    assertEquals(1, f.queries().listCustomerWorkOrders(
        new OperationsQueries.ListCustomerWorkOrdersQuery(10L, 300L)).size());
    assertEquals(0, f.queries().dashboard(10L).openWorkOrders());
    assertThrows(BusinessException.class, () -> f.commands().transitionWorkOrder(
        new OperationsCommands.TransitionWorkOrderCommand(10L, created.id(), "verify", 7L)));
  }

  private static JdbcDataSource newSagaDataSource() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ops_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = OperationsApplicationTest.class
             .getResourceAsStream("/db/extensions/V102__durable_saga_tables.sql")) {
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    return ds;
  }

  @Test
  void renovationCreatesConflictTaskAndSagaHonoursUnknownOutcome() throws Exception {
    Fixture f = fixture();
    var renovation = f.commands().createRenovation(new OperationsCommands.CreateRenovationCommand(
        10L, "REN-001", 900L, NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(5)),
        "kitchen", List.of(new OperationsCommands.CreateRenovationCommand.TimeWindowCommand(
            NOW.plus(Duration.ofDays(3)), NOW.plus(Duration.ofDays(6)))), 7L));
    assertEquals("DRAFT", renovation.status().name());
    assertEquals(1, f.repo().conflictTasks.size());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("operations.conflict-task.created.v1")));

    f.commands().actRenovation(new OperationsCommands.RenovationActionCommand(10L, renovation.id(), "submit", 7L));
    f.commands().actRenovation(new OperationsCommands.RenovationActionCommand(10L, renovation.id(), "approve", 7L));

    JdbcDataSource ds = newSagaDataSource();
    AtomicLong sagaIds = new AtomicLong(5000L);
    JdbcSagaStore store = new JdbcSagaStore(sagaIds::incrementAndGet, CLOCK);
    List<String> alerts = new ArrayList<>();
    DurableSagaExecutor executor = new DurableSagaExecutor(
        store, new SagaRetryPolicy(10, 3), (saga, reason) -> alerts.add(reason), CLOCK);

    RenovationConflictSagaCoordinator conflictSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), portOf(ScheduleBlockPort.Outcome.CONFLICT), null, CLOCK, ds, store, executor);
    var task = conflictSaga.startWithScheduleBlock(10L, renovation.id(), 500L, "CT-SAGA");
    assertTrue(task.isPresent());
    assertEquals("OPEN", task.get().status.name());
    assertEquals(SagaStatus.COMPLETED, conflictSaga.findStartSaga(10L, renovation.id(), 500L).orElseThrow().status());

    AtomicInteger unknownBlockCalls = new AtomicInteger();
    ScheduleBlockPort unknownPort = new ScheduleBlockPort() {
      @Override
      public Outcome block(long tenantId, long resourceUnitId, long sourceId, String sourceType) {
        unknownBlockCalls.incrementAndGet();
        return Outcome.UNKNOWN;
      }

      @Override
      public Outcome release(long tenantId, long resourceUnitId, long sourceId) {
        return Outcome.UNKNOWN;
      }
    };
    RenovationConflictSagaCoordinator unknownSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), unknownPort, null, CLOCK, ds, store, executor);
    assertFalse(unknownSaga.startWithScheduleBlock(10L, renovation.id(), 501L, "CT-UNKNOWN").isPresent());
    assertEquals("APPROVED", f.repo().findRenovation(10L, renovation.id()).orElseThrow().status.name());
    assertEquals(SagaStatus.MANUAL_INTERVENTION,
        unknownSaga.findStartSaga(10L, renovation.id(), 501L).orElseThrow().status());
    assertEquals(1, alerts.size());
    // Re-driving UNKNOWN saga must never blindly retry schedule block.
    unknownSaga.startWithScheduleBlock(10L, renovation.id(), 501L, "CT-UNKNOWN");
    assertEquals(1, unknownBlockCalls.get());

    RenovationConflictSagaCoordinator okSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), portOf(ScheduleBlockPort.Outcome.BLOCKED), f.events()::addAll, CLOCK, ds, store, executor);
    assertFalse(okSaga.startWithScheduleBlock(10L, renovation.id(), 502L, "CT-OK").isPresent());
    assertEquals("IN_PROGRESS", f.repo().findRenovation(10L, renovation.id()).orElseThrow().status.name());
    assertEquals(SagaStatus.COMPLETED, okSaga.findStartSaga(10L, renovation.id(), 502L).orElseThrow().status());
    okSaga.completeAndRelease(10L, renovation.id());
    assertEquals("COMPLETED", f.repo().findRenovation(10L, renovation.id()).orElseThrow().status.name());
    assertEquals(SagaStatus.COMPLETED, okSaga.findCompleteSaga(10L, renovation.id()).orElseThrow().status());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("operations.renovation.started.v1")));

    // Crash recovery skips already-settled schedule block step and completes start step via SagaRecoveryJob
    var ren2 = f.commands().createRenovation(new OperationsCommands.CreateRenovationCommand(
        10L, "REN-002", 901L, NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(3)),
        "bath", List.of(), 7L));
    f.commands().actRenovation(new OperationsCommands.RenovationActionCommand(10L, ren2.id(), "submit", 7L));
    f.commands().actRenovation(new OperationsCommands.RenovationActionCommand(10L, ren2.id(), "approve", 7L));
    AtomicInteger blockCalls = new AtomicInteger();
    AtomicInteger publishAttempts = new AtomicInteger();
    ScheduleBlockPort countingPort = new ScheduleBlockPort() {
      @Override
      public Outcome block(long tenantId, long resourceUnitId, long sourceId, String sourceType) {
        blockCalls.incrementAndGet();
        return Outcome.BLOCKED;
      }

      @Override
      public Outcome release(long tenantId, long resourceUnitId, long sourceId) {
        return Outcome.BLOCKED;
      }
    };
    RenovationConflictSagaCoordinator crashSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), countingPort,
        evts -> {
          if (publishAttempts.incrementAndGet() == 1) {
            throw new IllegalStateException("broker down");
          }
          f.events().addAll(evts);
        },
        CLOCK, ds, store, executor);
    crashSaga.startWithScheduleBlock(10L, ren2.id(), 503L, "CT-CRASH");
    assertEquals(SagaStatus.RETRY_WAIT, crashSaga.findStartSaga(10L, ren2.id(), 503L).orElseThrow().status());
    assertEquals(1, blockCalls.get());

    try (Connection conn = ds.getConnection()) {
      SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
          store,
          new DurableSagaExecutor(store, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
              Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC)),
          SagaRecoveryJob.registry(crashSaga.recoveryDefinitions().toArray(cc.ivera.alop.framework.saga.SagaDefinition[]::new)),
          SagaAlertSink.noop(),
          Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC),
          60);
      SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(conn, 10);
      assertEquals(1, outcome.driven());
    }
    assertEquals(1, blockCalls.get());
    assertEquals(SagaStatus.COMPLETED, crashSaga.findStartSaga(10L, ren2.id(), 503L).orElseThrow().status());
  }

  @Test
  void maintenanceComplaintHandoverAndSlaScan() {
    Fixture f = fixture();
    assertThrows(BusinessException.class, () -> f.commands().createMaintenance(
        new OperationsCommands.CreateMaintenanceCommand(10L, "MNT-001", 900L, false,
            NOW, NOW.plus(Duration.ofHours(1)), "leak", true, false)));
    var maintenance = f.commands().createMaintenance(
        new OperationsCommands.CreateMaintenanceCommand(10L, "MNT-002", 900L, true,
            NOW, NOW.plus(Duration.ofHours(1)), "leak", true, true));
    assertEquals("PLANNED", maintenance.status().name());
    f.commands().actMaintenance(new OperationsCommands.MaintenanceActionCommand(10L, maintenance.id(), "start"));
    var done = f.commands().actMaintenance(
        new OperationsCommands.MaintenanceActionCommand(10L, maintenance.id(), "complete"));
    assertEquals("COMPLETED", done.status().name());

    var complaint = f.commands().createComplaint(new OperationsCommands.CreateComplaintCommand(
        10L, "CMP-001", 300L, null, "NOISE", "night noise"));
    f.commands().actComplaint(new OperationsCommands.ComplaintActionCommand(10L, complaint.id(), "startProcessing", null));
    var resolved = f.commands().actComplaint(
        new OperationsCommands.ComplaintActionCommand(10L, complaint.id(), "resolve", "warned"));
    assertEquals("RESOLVED", resolved.status().name());
    assertEquals(1, f.queries().listCustomerComplaints(
        new OperationsQueries.ListCustomerComplaintsQuery(10L, 300L)).size());

    var handover = f.commands().createHandover(new OperationsCommands.CreateHandoverCommand(
        10L, "HO-001", 200L, 900L, HandoverType.MOVE_IN, false));
    f.commands().actHandover(new OperationsCommands.HandoverActionCommand(10L, handover.id(), "start"));
    f.commands().recordHandoverReading(new OperationsCommands.RecordHandoverReadingCommand(
        10L, handover.id(), "WATER", new BigDecimal("10.00"), 501L));
    f.commands().recordHandoverReading(new OperationsCommands.RecordHandoverReadingCommand(
        10L, handover.id(), "ELECTRICITY", new BigDecimal("20.00"), 502L));
    f.commands().recordParkingHandover(new OperationsCommands.RecordParkingHandoverCommand(
        10L, handover.id(), "B1-101", "京A12345", "ACTIVE"));
    f.commands().actHandover(new OperationsCommands.HandoverActionCommand(10L, handover.id(), "submitConfirm"));
    var completed = f.commands().actHandover(
        new OperationsCommands.HandoverActionCommand(10L, handover.id(), "confirm"));
    assertEquals("COMPLETED", completed.status().name());
    assertEquals(2, completed.evidence().size());

    // SLA scan emits violation event for an overdue open work order.
    f.commands().createWorkOrder(new OperationsCommands.CreateWorkOrderCommand(
        10L, "WO-SLA", WorkOrderType.REPAIR, 900L, null, null, null, WorkOrderPriority.URGENT,
        NOW.plus(Duration.ofHours(1)), "overdue", 7L));
    var violations = f.commands().scanSla(new OperationsCommands.ScanSlaCommand(
        10L, NOW.plus(Duration.ofHours(2))));
    assertEquals(1, violations.size());
    assertEquals("operations.work-order.sla-violated.v1",
        f.events().stream().filter(e -> e.eventType().contains("sla-violated")).findFirst().orElseThrow().eventType());
  }
}
