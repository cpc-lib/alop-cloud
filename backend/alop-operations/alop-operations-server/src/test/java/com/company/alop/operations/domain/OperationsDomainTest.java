package com.company.alop.operations.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.ComplaintStatus;
import com.company.alop.operations.api.enums.HandoverStatus;
import com.company.alop.operations.api.enums.HandoverType;
import com.company.alop.operations.api.enums.MaintenanceStatus;
import com.company.alop.operations.api.enums.RenovationStatus;
import com.company.alop.operations.api.enums.WorkOrderPriority;
import com.company.alop.operations.api.enums.WorkOrderStatus;
import com.company.alop.operations.api.enums.WorkOrderType;
import com.company.alop.operations.domain.cleaning.CleaningTask;
import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.customerissue.Complaint;
import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import com.company.alop.operations.domain.inspection.InspectionTask;
import com.company.alop.operations.domain.maintenance.MaintenanceOrder;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.model.TimeWindow;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.security.SecurityIncident;
import com.company.alop.operations.domain.service.OperationsDomainService;
import com.company.alop.operations.domain.sla.SlaPolicy;
import com.company.alop.operations.domain.specification.RenovationConflictSpecification;
import com.company.alop.operations.domain.specification.SlaBreachedSpecification;
import com.company.alop.operations.domain.specification.WorkOrderOpenSpecification;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import com.company.alop.operations.domain.workorder.WorkOrderStateMachine;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperationsDomainTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private final OperationsDomainService domain = new OperationsDomainService();

  @Test
  void workOrderFollowsFrozenStateMachineAndRejectsInvalidTransitions() {
    OperationWorkOrder wo = domain.createWorkOrder(1L, 10L, "WO-001", WorkOrderType.REPAIR,
        900L, 300L, 200L, null, WorkOrderPriority.HIGH, null, "AC leak", NOW);
    assertEquals(WorkOrderStatus.OPEN, wo.status);
    assertNotNull(wo.slaDueAt);
    assertEquals(8, Duration.between(NOW, wo.slaDueAt).toHours());

    assertThrows(BusinessException.class, () -> wo.start(NOW));
    long previous = wo.assign(42L, NOW);
    assertEquals(0L, previous);
    assertEquals(WorkOrderStatus.ASSIGNED, wo.status);
    wo.start(NOW);
    wo.submitVerification(NOW);
    assertThrows(BusinessException.class, () -> wo.cancel(NOW));
    wo.verify(NOW);
    wo.close(NOW);
    assertEquals(WorkOrderStatus.CLOSED, wo.status);
    assertEquals(5, wo.version);
    assertFalse(WorkOrderStateMachine.canTransition(WorkOrderStatus.CLOSED, WorkOrderStatus.OPEN));
    assertTrue(WorkOrderStateMachine.nextStates(WorkOrderStatus.OPEN)
        .contains(WorkOrderStatus.CANCELLED));

    OperationWorkOrder cancelled = domain.createWorkOrder(2L, 10L, "WO-002", WorkOrderType.CLEANING,
        901L, null, null, null, WorkOrderPriority.LOW, null, null, NOW);
    cancelled.cancel(NOW);
    assertEquals(WorkOrderStatus.CANCELLED, cancelled.status);
    assertThrows(BusinessException.class, () -> cancelled.assign(1L, NOW));
  }

  @Test
  void renovationStateMachineAndFutureLeaseConflictDetection() {
    RenovationOrder reno = domain.createRenovation(1L, 10L, "REN-001", 900L,
        NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(5)), "kitchen");
    assertEquals(RenovationStatus.DRAFT, reno.status);
    reno.submit();
    reno.approve();
    reno.start();
    assertEquals(RenovationStatus.IN_PROGRESS, reno.status);
    reno.complete();
    assertEquals(RenovationStatus.COMPLETED, reno.status);
    assertThrows(BusinessException.class, reno::complete);

    RenovationOrder conflict = domain.createRenovation(2L, 10L, "REN-002", 900L,
        NOW.plus(Duration.ofDays(3)), NOW.plus(Duration.ofDays(6)), "bath");
    List<TimeWindow> conflicts = domain.detectRenovationConflicts(conflict, List.of(
        new TimeWindow(NOW.plus(Duration.ofDays(2)), NOW.plus(Duration.ofDays(4)))));
    assertEquals(1, conflicts.size());
    assertFalse(new RenovationConflictSpecification(
        NOW.plus(Duration.ofDays(3)), NOW.plus(Duration.ofDays(4))).isSatisfiedBy(conflict));

    RenovationOrder rejected = domain.createRenovation(3L, 10L, "REN-003", 901L,
        NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(2)), "paint");
    rejected.submit();
    rejected.reject();
    assertEquals(RenovationStatus.DRAFT, rejected.status);
    rejected.cancel();
    assertEquals(RenovationStatus.CANCELLED, rejected.status);

    assertThrows(BusinessException.class, () -> new TimeWindow(NOW, NOW));
  }

  @Test
  void maintenanceCannotSilentlyBreakActiveLease() {
    assertThrows(BusinessException.class, () -> domain.createMaintenance(
        1L, 10L, "MNT-001", 900L, true, NOW, NOW.plus(Duration.ofHours(2)),
        "pipe burst", true, false));
    MaintenanceOrder order = domain.createMaintenance(
        2L, 10L, "MNT-002", 900L, true, NOW, NOW.plus(Duration.ofHours(2)),
        "pipe burst", true, true);
    assertEquals(MaintenanceStatus.PLANNED, order.status);
    order.start();
    order.complete();
    assertEquals(MaintenanceStatus.COMPLETED, order.status);
  }

  @Test
  void handoverEnforcesUtilityReadingsSettlementAndParkingFacts() {
    HandoverOperation moveIn = domain.createHandover(
        1L, 10L, "HO-001", 200L, 900L, HandoverType.MOVE_IN, false);
    moveIn.start();
    assertThrows(BusinessException.class, moveIn::submitConfirm);
    moveIn.recordWaterReading(new BigDecimal("12.50"), 501L);
    moveIn.recordElectricityReading(new BigDecimal("230.00"), 502L);
    moveIn.recordParkingHandover("B1-101", "京A12345", "ACTIVE");
    moveIn.submitConfirm();
    moveIn.confirm();
    assertEquals(HandoverStatus.COMPLETED, moveIn.status);
    assertEquals("B1-101", moveIn.parkingSpaceNo);
    assertEquals(2, moveIn.evidence.size());

    HandoverOperation moveOut = domain.createHandover(
        2L, 10L, "HO-002", 200L, 900L, HandoverType.MOVE_OUT, false);
    moveOut.start();
    moveOut.recordWaterReading(new BigDecimal("20.00"), 601L);
    moveOut.recordElectricityReading(new BigDecimal("280.00"), 602L);
    assertThrows(BusinessException.class, moveOut::submitConfirm);
    moveOut.markUtilitySettled();
    moveOut.submitConfirm();
    assertEquals(HandoverStatus.PENDING_CONFIRMATION, moveOut.status);
    moveOut.confirm();
    assertEquals(HandoverStatus.COMPLETED, moveOut.status);

    HandoverOperation fixed = domain.createHandover(
        3L, 10L, "HO-003", 200L, 901L, HandoverType.MOVE_OUT, true);
    fixed.start();
    fixed.recordWaterReading(new BigDecimal("1.00"), 701L);
    fixed.recordElectricityReading(new BigDecimal("2.00"), 702L);
    fixed.submitConfirm();
    assertThrows(BusinessException.class, fixed::cancelBeforeFinal);
  }

  @Test
  void complaintCleaningInspectionSecurityAndConflictTaskLifecycle() {
    Complaint complaint = Complaint.create(1L, 10L, "CMP-001", 300L, 1L,
        "NOISE", "night noise", NOW);
    complaint.startProcessing();
    complaint.resolve("warning issued");
    complaint.close();
    assertEquals(ComplaintStatus.CLOSED, complaint.status);

    CleaningTask cleaning = CleaningTask.create(1L, 10L, "CLN-001", 900L, NOW);
    cleaning.assign(42L);
    cleaning.start();
    cleaning.complete();
    assertEquals("COMPLETED", cleaning.status.name());

    InspectionTask inspection = InspectionTask.create(1L, 10L, "INS-001", 900L,
        "FIRE_SAFETY", NOW);
    inspection.start();
    inspection.complete("all ok");
    assertEquals("COMPLETED", inspection.status.name());

    SecurityIncident incident = SecurityIncident.report(1L, 10L, "SEC-001", 900L,
        "HIGH", "door forced", NOW);
    incident.acknowledge();
    incident.resolve("lock replaced");
    incident.close();
    assertEquals("CLOSED", incident.status.name());

    ConflictTask task = ConflictTask.create(1L, 10L, "CT-001", 900L, "RENOVATION", 2L,
        NOW, NOW.plus(Duration.ofHours(3)));
    task.resolve("rescheduled");
    assertEquals("RESOLVED", task.status.name());
    assertThrows(BusinessException.class, () -> task.resolve("again"));
  }

  @Test
  void slaEvaluationAndSpecifications() {
    OperationWorkOrder wo = OperationWorkOrder.create(1L, 10L, "WO-SLA", WorkOrderType.REPAIR,
        900L, null, null, null, WorkOrderPriority.URGENT, NOW.plus(Duration.ofHours(1)),
        null, NOW);
    assertTrue(new WorkOrderOpenSpecification().isSatisfiedBy(wo));
    assertTrue(new SlaBreachedSpecification(NOW.plus(Duration.ofHours(2))).isSatisfiedBy(wo));
    assertFalse(new SlaBreachedSpecification(NOW).isSatisfiedBy(wo));
    var event = domain.evaluateSla(wo, NOW.plus(Duration.ofHours(2))).orElseThrow();
    assertEquals("operations.work-order.sla-violated.v1", event.eventType());
    assertEquals("RESOLUTION_DUE", event.slaType());
    assertTrue(event.triggerKey().contains("SLA_DUE"));
    assertEquals(Duration.ofHours(4), SlaPolicy.defaultFor(WorkOrderPriority.URGENT).resolutionTime());
    assertThrows(BusinessException.class, () -> domain.createWorkOrder(
        2L, 10L, "WO-BAD", WorkOrderType.REPAIR, null, null, null, null,
        WorkOrderPriority.LOW, NOW.minus(Duration.ofHours(1)), null, NOW));
    try {
      domain.createWorkOrder(3L, 10L, "WO-BAD2", WorkOrderType.REPAIR, null, null, null, null,
          WorkOrderPriority.LOW, NOW.minus(Duration.ofHours(1)), null, NOW);
    } catch (BusinessException ex) {
      assertEquals(OperationsErrors.SLA_POLICY_INVALID.code(), ex.error().code());
    }
  }
}
