package com.company.alop.ownersettlement.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.SettlementBatchType;
import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementRuleStatus;
import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.domain.adjustmentbatch.AdjustmentBatchFactory;
import com.company.alop.ownersettlement.domain.eligibility.EligibleSourceFact;
import com.company.alop.ownersettlement.domain.eligibility.SourceEligibilityGuard;
import com.company.alop.ownersettlement.domain.model.DateRange;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import com.company.alop.ownersettlement.domain.owner.OwnerOperatingAgreement;
import com.company.alop.ownersettlement.domain.policy.AgreementIntervalPolicy;
import com.company.alop.ownersettlement.domain.policy.SettlementCalculationPolicy;
import com.company.alop.ownersettlement.domain.service.OwnerSettlementCalculator;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import com.company.alop.ownersettlement.domain.settlementrule.RuleTier;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
import com.company.alop.ownersettlement.domain.statement.OwnerStatement;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class OwnerSettlementDomainTest {

  private static final Instant NOW = Instant.parse("2026-07-31T00:00:00Z");
  private static final DateRange JULY_2026 = new DateRange(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1));

  @Test
  void workedExampleCalculatesPriorityOrderAndSnapshotsRuleVersion() {
    OwnerOperatingAgreement agreement = OwnerOperatingAgreement.create(
        1L, 10L, 100L, 200L, "OA-001", LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), NOW);
    SettlementRule rule = new SettlementRule(
        11L, 10L, 1L, SettlementRuleType.FIXED_PERCENTAGE, "{\"commissionRate\":0.08}",
        SettlementRuleSpec.fixedPercentage(new BigDecimal("0.08")),
        LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), 3, SettlementRuleStatus.ACTIVE);

    List<EligibleSourceFact> facts = List.of(
        new EligibleSourceFact(10L, 100L, 200L, SourceReference.of(SettlementSourceType.TAX_ADJUSTMENT, "TX-1"),
            SettlementLineCategory.TAX_ADJUSTMENT, MoneyAmount.of("-30.00"), LocalDate.of(2026, 7, 15), true),
        new EligibleSourceFact(10L, 100L, 200L, SourceReference.of(SettlementSourceType.RECEIVABLE_ALLOCATION, "RA-1"),
            SettlementLineCategory.REVENUE, MoneyAmount.of("10000.00"), LocalDate.of(2026, 7, 10), true),
        new EligibleSourceFact(10L, 100L, 200L, SourceReference.of(SettlementSourceType.EXPENSE, "PM-1"),
            SettlementLineCategory.PROPERTY_MANAGEMENT, MoneyAmount.of("200.00"), LocalDate.of(2026, 7, 12), true),
        new EligibleSourceFact(10L, 100L, 200L, SourceReference.of(SettlementSourceType.EXPENSE, "MT-1"),
            SettlementLineCategory.MAINTENANCE, MoneyAmount.of("50.00"), LocalDate.of(2026, 7, 13), true));

    OwnerSettlementCalculator calculator = new OwnerSettlementCalculator();
    SourceEligibilityGuard guard = new SourceEligibilityGuard();
    AtomicLong ids = new AtomicLong(1000L);
    List<OwnerSettlementItem> items = calculator.calculateItems(
        500L, JULY_2026, facts, List.of(agreement), List.of(rule), guard, ids::incrementAndGet);

    OwnerSettlementBatch batch = OwnerSettlementBatch.createDraft(
        500L, 10L, "OSB-202607", 100L, JULY_2026.start(), JULY_2026.end(), "CNY", NOW);
    batch.applyCalculatedItems(items, NOW);

    assertEquals(OwnerSettlementStatus.CALCULATED, batch.status());
    assertEquals(MoneyAmount.of("10000.00"), batch.grossEligibleAmount());
    assertEquals(MoneyAmount.of("1020.00"), batch.deductionAmount());
    assertEquals(MoneyAmount.of("8980.00"), batch.payableAmount());
    assertEquals(SettlementLineCategory.REVENUE, batch.items().get(0).category());
    assertEquals(SettlementLineCategory.TAX_ADJUSTMENT, batch.items().get(3).category());
    assertTrue(batch.items().get(0).calculationTraceJson().contains("\"versionNo\":3"));

    // INV-OS-4: closed/CALCULATED batch is immutable
    OwnerSettlementDomainException immutableEx =
        assertThrows(OwnerSettlementDomainException.class, () -> batch.applyCalculatedItems(items, NOW));
    assertEquals(OwnerSettlementErrors.OS_BATCH_IMMUTABLE, immutableEx.errorCode());
  }

  @Test
  void tieredPercentageAndMinimumGuaranteeRulesApplyCorrectly() {
    SettlementCalculationPolicy policy = new SettlementCalculationPolicy();
    SettlementRule tiered = new SettlementRule(
        1L, 10L, 1L, SettlementRuleType.TIERED_PERCENTAGE, "{}",
        SettlementRuleSpec.tieredPercentage(List.of(
            new RuleTier(new BigDecimal("5000"), new BigDecimal("0.10")),
            new RuleTier(null, new BigDecimal("0.05")))),
        LocalDate.of(2026, 1, 1), null, 1, SettlementRuleStatus.ACTIVE);
    assertEquals(MoneyAmount.of("500.00"),
        policy.applyRevenueRule(MoneyAmount.of("5000.00"), tiered).commissionDeduction());
    assertEquals(MoneyAmount.of("500.00"),
        policy.applyRevenueRule(MoneyAmount.of("10000.00"), tiered).commissionDeduction());

    SettlementRule guarantee = new SettlementRule(
        2L, 10L, 1L, SettlementRuleType.MINIMUM_GUARANTEE, "{}",
        SettlementRuleSpec.minimumGuarantee(MoneyAmount.of("8000.00"), new BigDecimal("0.10")),
        LocalDate.of(2026, 1, 1), null, 1, SettlementRuleStatus.ACTIVE);
    var outcome = policy.applyRevenueRule(MoneyAmount.of("5000.00"), guarantee);
    assertEquals(MoneyAmount.of("8000.00"),
        outcome.ownerGrossShare().subtract(outcome.commissionDeduction()));
  }

  @Test
  void adjustmentBatchReversesOriginalWithoutMutatingIt() {
    OwnerSettlementBatch original = OwnerSettlementBatch.createDraft(
        1L, 10L, "OSB-1", 100L, JULY_2026.start(), JULY_2026.end(), "CNY", NOW);
    OwnerSettlementItem priorItem = new OwnerSettlementItem(
        10L, 10L, 1L, SourceReference.of(SettlementSourceType.BILL, "B-1"),
        SettlementLineCategory.REVENUE, MoneyAmount.of("1000.00"), MoneyAmount.of("100.00"),
        MoneyAmount.of("900.00"), "{}");
    original.applyCalculatedItems(List.of(priorItem), NOW);

    OwnerSettlementItem corrected = new OwnerSettlementItem(
        20L, 10L, 2L, SourceReference.of(SettlementSourceType.BILL, "B-1-CORR"),
        SettlementLineCategory.REVENUE, MoneyAmount.of("1200.00"), MoneyAmount.of("120.00"),
        MoneyAmount.of("1080.00"), "{}");

    OwnerSettlementBatch adj = new AdjustmentBatchFactory().createAdjustmentBatch(
        2L, "OSB-1-ADJ", original, List.of(corrected), "Late rent adjustment",
        new AtomicLong(500L)::incrementAndGet, NOW);

    assertEquals(SettlementBatchType.ADJUSTMENT, adj.batchType());
    assertEquals(Long.valueOf(1L), adj.originalBatchId());
    assertEquals(MoneyAmount.of("180.00"), adj.payableAmount());
    // Original batch remains unchanged
    assertEquals(MoneyAmount.of("900.00"), original.payableAmount());
    assertEquals(1, original.items().size());
  }

  @Test
  void agreementIntervalOverlapRejectedAndAdjacentAllowed() {
    AgreementIntervalPolicy policy = new AgreementIntervalPolicy();
    OwnerOperatingAgreement a1 = OwnerOperatingAgreement.create(
        1L, 10L, 100L, 200L, "OA-1", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 7, 1), NOW);
    OwnerOperatingAgreement overlapping = OwnerOperatingAgreement.create(
        2L, 10L, 100L, 200L, "OA-2", LocalDate.of(2026, 6, 1), LocalDate.of(2026, 12, 31), NOW);
    OwnerOperatingAgreement adjacent = OwnerOperatingAgreement.create(
        3L, 10L, 100L, 200L, "OA-3", LocalDate.of(2026, 7, 1), LocalDate.of(2027, 1, 1), NOW);

    OwnerSettlementDomainException ex = assertThrows(
        OwnerSettlementDomainException.class, () -> policy.assertNoAgreementOverlap(overlapping, List.of(a1)));
    assertEquals(OwnerSettlementErrors.OS_AGREEMENT_INTERVAL_OVERLAP, ex.errorCode());
    policy.assertNoAgreementOverlap(adjacent, List.of(a1));
  }

  @Test
  void duplicateSourceAndOrphanItemAndNegativePayableRejected() {
    SourceEligibilityGuard guard = new SourceEligibilityGuard();
    SourceReference ref = SourceReference.of(SettlementSourceType.BILL, "B-99");
    guard.reserveOrThrow(10L, 100L, ref);
    OwnerSettlementDomainException dup = assertThrows(
        OwnerSettlementDomainException.class, () -> guard.reserveOrThrow(10L, 100L, ref));
    assertEquals(OwnerSettlementErrors.OS_SOURCE_ALREADY_CONSUMED, dup.errorCode());

    OwnerSettlementDomainException orphan = assertThrows(
        OwnerSettlementDomainException.class, () -> SourceReference.of(SettlementSourceType.BILL, "  "));
    assertEquals(OwnerSettlementErrors.OS_ORPHAN_ITEM, orphan.errorCode());

    OwnerSettlementBatch batch = OwnerSettlementBatch.createDraft(
        9L, 10L, "OSB-NEG", 100L, JULY_2026.start(), JULY_2026.end(), "CNY", NOW);
    OwnerSettlementItem bigDeduction = new OwnerSettlementItem(
        90L, 10L, 9L, SourceReference.of(SettlementSourceType.EXPENSE, "EX-1"),
        SettlementLineCategory.MAINTENANCE, MoneyAmount.ZERO, MoneyAmount.of("500.00"),
        MoneyAmount.of("-500.00"), "{}");
    OwnerSettlementDomainException neg = assertThrows(
        OwnerSettlementDomainException.class, () -> batch.applyCalculatedItems(List.of(bigDeduction), NOW));
    assertEquals(OwnerSettlementErrors.OS_PAYABLE_NEGATIVE, neg.errorCode());
  }

  @Test
  void stateMachineEnforcesTransitionsAndCancellationBeforePayableOnly() {
    assertTrue(OwnerSettlementStatus.REVIEWING.canTransitionTo(OwnerSettlementStatus.REJECTED));
    assertTrue(OwnerSettlementStatus.REJECTED.canTransitionTo(OwnerSettlementStatus.DRAFT));
    assertTrue(OwnerSettlementStatus.PAYING.canTransitionTo(OwnerSettlementStatus.UNKNOWN));
    assertTrue(OwnerSettlementStatus.UNKNOWN.canTransitionTo(OwnerSettlementStatus.PAID));
    assertFalse(OwnerSettlementStatus.DRAFT.canTransitionTo(OwnerSettlementStatus.APPROVED));

    OwnerStatement stmt = new OwnerStatement(
        1L, 10L, "ST-1", 100L, JULY_2026.start(), JULY_2026.end(),
        MoneyAmount.of("1000.00"), MoneyAmount.of("100.00"), MoneyAmount.of("900.00"),
        "CNY", List.of(1L), OwnerSettlementStatus.REVIEWING, null, null, 0, NOW, NOW);
    stmt.approve(0, "Looks good", NOW);
    assertEquals(OwnerSettlementStatus.APPROVED, stmt.status());
    stmt.cancel(1, "Cancelled before AP payable", NOW);
    assertEquals(OwnerSettlementStatus.CANCELLED, stmt.status());
  }
}
