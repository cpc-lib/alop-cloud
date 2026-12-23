package com.company.alop.operations.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.HandoverType;
import com.company.alop.operations.api.enums.WorkOrderPriority;
import com.company.alop.operations.api.enums.WorkOrderStatus;
import com.company.alop.operations.api.enums.WorkOrderType;
import com.company.alop.operations.application.command.OperationsCommandHandler;
import com.company.alop.operations.application.command.OperationsCommands;
import com.company.alop.operations.application.query.OperationsQueries;
import com.company.alop.operations.application.query.OperationsQueryHandler;
import com.company.alop.operations.application.saga.RenovationConflictSagaCoordinator;
import com.company.alop.operations.application.saga.ScheduleBlockPort;
import com.company.alop.operations.domain.event.DomainEvent;
import com.company.alop.operations.domain.service.OperationsDomainService;
import com.company.alop.operations.support.InMemoryOperationsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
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

  @Test
  void renovationCreatesConflictTaskAndSagaHonoursUnknownOutcome() {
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

    RenovationConflictSagaCoordinator conflictSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), portOf(ScheduleBlockPort.Outcome.CONFLICT));
    var task = conflictSaga.startWithScheduleBlock(10L, renovation.id(), 500L, "CT-SAGA");
    assertTrue(task.isPresent());
    assertEquals("OPEN", task.get().status.name());

    RenovationConflictSagaCoordinator unknownSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), portOf(ScheduleBlockPort.Outcome.UNKNOWN));
    assertFalse(unknownSaga.startWithScheduleBlock(10L, renovation.id(), 501L, "CT-UNKNOWN").isPresent());
    assertEquals("APPROVED", f.repo().findRenovation(10L, renovation.id()).orElseThrow().status.name());

    RenovationConflictSagaCoordinator okSaga = new RenovationConflictSagaCoordinator(
        f.repo(), f.repo(), portOf(ScheduleBlockPort.Outcome.BLOCKED), f.events()::addAll);
    assertFalse(okSaga.startWithScheduleBlock(10L, renovation.id(), 502L, "CT-OK").isPresent());
    assertEquals("IN_PROGRESS", f.repo().findRenovation(10L, renovation.id()).orElseThrow().status.name());
    okSaga.completeAndRelease(10L, renovation.id());
    assertEquals("COMPLETED", f.repo().findRenovation(10L, renovation.id()).orElseThrow().status.name());
    assertTrue(f.events().stream().anyMatch(e -> e.eventType().equals("operations.renovation.started.v1")));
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
