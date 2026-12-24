package com.company.alop.billing.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.billing.api.dto.BillView;
import com.company.alop.billing.api.dto.BillingPlanView;
import com.company.alop.billing.api.enums.BillStatus;
import com.company.alop.billing.api.enums.BillingPlanStatus;
import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.api.enums.UtilityType;
import com.company.alop.billing.application.assembler.BillingViewAssembler;
import com.company.alop.billing.application.command.CalculateParkingRentCommand;
import com.company.alop.billing.application.command.CalculateUtilityChargeCommand;
import com.company.alop.billing.application.command.CreateBillingRulesFromAgreementCommand;
import com.company.alop.billing.application.command.CreatePropertyManagementFeeRuleCommand;
import com.company.alop.billing.application.command.CreateUtilityTariffPlanCommand;
import com.company.alop.billing.application.command.IssueBillCommand;
import com.company.alop.billing.application.command.MaterializeBillingPlanCommand;
import com.company.alop.billing.application.command.RecalculateFuturePlanCommand;
import com.company.alop.billing.application.query.GetBillDetailQuery;
import com.company.alop.billing.application.query.GetBillingPlanQuery;
import com.company.alop.billing.application.query.PreviewPropertyManagementFeeQuery;
import com.company.alop.billing.application.query.PreviewUtilityChargeQuery;
import com.company.alop.billing.application.saga.BillingSagaCoordinator;
import com.company.alop.billing.application.saga.BillingSagaStep;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.domain.billingplan.BillingPlan;
import com.company.alop.billing.domain.policy.ParkingRentPolicy;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.infrastructure.integration.FinanceIntegrationStatus;
import com.company.alop.billing.infrastructure.integration.FinanceReceivableIntegrationTask;
import com.company.alop.billing.infrastructure.integration.IntegrationTaskGuard;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BillingApplicationLayerTest {

  @Test
  void assemblerConvertsBillAndPlanToApiViews() {
    Bill bill = new Bill(
        10L, 1L, "B-10", 20L, 30L,
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
        LocalDate.of(2027, 1, 10));
    bill.addItem(new BillItem(
        11L, 1L, "RENT", "Jan rent", BigDecimal.ONE, new BigDecimal("5000.00"),
        new BigDecimal("100.00"), 99L, "{\"rule\":99}"));
    bill.issue();

    BillView view = BillingViewAssembler.toBillView(bill);
    assertEquals(10L, view.id());
    assertEquals(BillStatus.ISSUED, view.status());
    assertEquals(new BigDecimal("4900.00"), view.payableAmount());
    assertEquals(1, view.items().size());

    BillingPlan plan = new BillingPlan(5L, 1L, 20L, 2);
    plan.activate();
    BillingPlanView planView = BillingViewAssembler.toBillingPlanView(plan, 4);
    assertEquals(BillingPlanStatus.ACTIVE, planView.status());
    assertEquals(4, planView.itemCount());
  }

  @Test
  void commandsAndQueriesValidateRequiredInvariants() {
    LocalDate start = LocalDate.of(2027, 1, 1);
    LocalDate end = LocalDate.of(2027, 12, 31);
    new CreateBillingRulesFromAgreementCommand(1L, 2L, 1, start, end, "k1");
    new MaterializeBillingPlanCommand(1L, 2L, 1, false);
    new IssueBillCommand(1L, 2L, 0, "k2");
    new RecalculateFuturePlanCommand(1L, 2L, 2, start, "renewal");
    new CreateUtilityTariffPlanCommand(
        1L, "W1", UtilityType.WATER, TariffPricingMode.FLAT, "CNY", "M3",
        Instant.parse("2027-01-01T00:00:00Z"), null,
        List.of(new TariffTier("FLAT", null, new BigDecimal("4.50"))));
    new CalculateUtilityChargeCommand(1L, 2L, 3L, Map.of());
    new CreatePropertyManagementFeeRuleCommand(
        1L, 2L, CalculationType.PER_AREA_PER_MONTH, 3,
        new BigDecimal("80"), new BigDecimal("15"), null, start, end);
    new CalculateParkingRentCommand(
        1L, 2L, 3L, ParkingRentPolicy.BindingMode.BUNDLED,
        new BigDecimal("600"), start, end);

    new GetBillingPlanQuery(1L, 2L, 1);
    new GetBillDetailQuery(1L, 2L);
    new PreviewUtilityChargeQuery(1L, 2L);
    new PreviewPropertyManagementFeeQuery(1L, 2L, 3L, start, end);

    assertThrows(IllegalArgumentException.class,
        () -> new CreatePropertyManagementFeeRuleCommand(
            1L, 2L, CalculationType.FIXED_PERIOD, 0, null, null, BigDecimal.TEN, start, end));
  }

  @Test
  void sagaCoordinatorAndIntegrationGuardRefuseBlindRetryOnUnknown() {
    Instant now = Instant.parse("2027-01-01T00:00:00Z");
    BillingSagaCoordinator coordinator = new BillingSagaCoordinator(2);
    BillingSagaStep initial = new BillingSagaStep(
        "CREATE_RECEIVABLE", "idem-1", BillingSagaStep.Status.PENDING, 0, null, now);
    BillingSagaStep running1 = coordinator.markRunning(initial, now);
    assertEquals(1, running1.attemptCount());

    BillingSagaStep unknown = coordinator.markUnknown(running1, "timeout", now);
    assertFalse(unknown.canSafelyRetry());
    assertThrows(IllegalStateException.class, () -> coordinator.markRunning(unknown, now));

    BillingSagaStep retryWait = coordinator.markRetryableFailure(running1, "503", now);
    assertEquals(BillingSagaStep.Status.RETRY_WAIT, retryWait.status());
    BillingSagaStep running2 = coordinator.markRunning(retryWait, now);
    BillingSagaStep terminal = coordinator.markRetryableFailure(running2, "503", now);
    assertEquals(BillingSagaStep.Status.FAILED_TERMINAL, terminal.status());

    FinanceReceivableIntegrationTask unknownTask = new FinanceReceivableIntegrationTask(
        1L, 10L, 20L, "billing.bill.issued.v1", "idem-2",
        FinanceIntegrationStatus.UNKNOWN, 1, "network timeout", null);
    assertFalse(IntegrationTaskGuard.isEligibleForRetry(unknownTask));
    assertThrows(IllegalStateException.class, () -> IntegrationTaskGuard.requireRetrySafe(unknownTask));

    FinanceReceivableIntegrationTask pendingTask = new FinanceReceivableIntegrationTask(
        2L, 10L, 20L, "billing.bill.issued.v1", "idem-3",
        FinanceIntegrationStatus.PENDING, 0, null, null);
    assertTrue(IntegrationTaskGuard.isEligibleForRetry(pendingTask));
  }
}
