package com.company.alop.finance.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.finance.api.enums.AccountingDirection;
import com.company.alop.finance.api.enums.ReceivableStatus;
import com.company.alop.finance.api.enums.RefundReservationStatus;
import com.company.alop.finance.api.enums.SecurityDepositStatus;
import com.company.alop.finance.api.enums.UnidentifiedCollectionStatus;
import com.company.alop.finance.domain.accounting.AccountingEntry;
import com.company.alop.finance.domain.accounting.AccountingLine;
import com.company.alop.finance.domain.adjustment.ReceivableAdjustment;
import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.customeradvance.CustomerAdvance;
import com.company.alop.finance.domain.dunning.DunningCase;
import com.company.alop.finance.domain.model.Money;
import com.company.alop.finance.domain.policy.FinanceAllocationPolicy;
import com.company.alop.finance.domain.policy.ReconciliationPolicy;
import com.company.alop.finance.domain.promisetopay.PromiseToPay;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.reconciliation.ReconciliationBatch;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.refundreservation.RefundReservationTarget;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.service.FinanceDomainService;
import com.company.alop.finance.domain.specification.ReceivableOverdueSpecification;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import com.company.alop.finance.domain.writeoff.WriteOffRequest;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FinanceDomainTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private static final LocalDate DUE = LocalDate.of(2026, 12, 10);

  @Test
  void receivableEnforcesAllocationInvariantsAndOverdueLifecycle() {
    Receivable r = Receivable.create(1L, 10L, "AR-1", 300L, 200L, 100L,
        "PROPERTY_MANAGEMENT_FEE", DUE, new BigDecimal("1000.00"), NOW);
    assertEquals(new BigDecimal("1000.00"), r.outstandingAmount);
    r.allocate(new BigDecimal("400.00"), NOW);
    assertEquals(ReceivableStatus.PARTIALLY_SETTLED, r.status);
    assertEquals(new BigDecimal("600.00"), r.outstandingAmount);
    assertThrows(BusinessException.class, () -> r.allocate(new BigDecimal("600.01"), NOW));
    assertTrue(r.markOverdue(LocalDate.of(2026, 12, 20), NOW));
    assertEquals(ReceivableStatus.OVERDUE, r.status);
    r.allocate(new BigDecimal("600.00"), NOW);
    assertEquals(ReceivableStatus.SETTLED, r.status);
    assertTrue(r.status.isTerminal());
    r.assertInvariants();
  }

  @Test
  void adjustmentMustBeApprovedBeforeApplyingToReceivable() {
    Receivable r = Receivable.create(1L, 10L, "AR-1", 300L, 200L, 100L,
        "RENT", DUE, new BigDecimal("1000.00"), NOW);
    ReceivableAdjustment adj = ReceivableAdjustment.create(
        2L, 10L, 1L, "UTILITY_CORRECTION", new BigDecimal("200.00"), "meter correction", 9L, NOW);
    assertThrows(BusinessException.class, () -> adj.applyTo(r, NOW));
    adj.approve("wf-1");
    adj.applyTo(r, NOW);
    assertEquals(new BigDecimal("1200.00"), r.receivableAmount);
    assertEquals(new BigDecimal("1200.00"), r.outstandingAmount);
    assertEquals(ReceivableAdjustment.Status.APPLIED, adj.status);
  }

  @Test
  void allocationReversalRestoresCollectionAndReceivableAtomically() {
    FinanceDomainService service = new FinanceDomainService();
    Receivable r = Receivable.create(1L, 10L, "AR-1", 300L, 200L, 100L,
        "RENT", DUE, new BigDecimal("1000.00"), NOW);
    CollectionRecord c = CollectionRecord.create(2L, 10L, "COL-1", 300L, "RECEIPT",
        "PAYMENT", 500L, "CNY", new BigDecimal("800.00"), NOW);
    PaymentAllocation allocation = service.allocate(3L, c, r, new BigDecimal("800.00"), "CNY", 9L, NOW);
    assertEquals("ALLOCATED", c.status.name());
    assertEquals("PARTIALLY_SETTLED", r.status.name());
    assertThrows(BusinessException.class, () -> FinanceAllocationPolicy.validateAllocation(
        c, r, new BigDecimal("1.00"), "CNY"));
    assertThrows(BusinessException.class, () -> FinanceAllocationPolicy.validateAllocation(
        c, r, new BigDecimal("1.00"), "USD"));
    var reversal = service.reverse(4L, allocation, c, r, "wrong target", 9L, NOW);
    assertEquals(new BigDecimal("800.00"), c.unallocatedAmount);
    assertEquals(new BigDecimal("1000.00"), r.outstandingAmount);
    assertEquals("REVERSED", allocation.status.name());
    assertEquals("wrong target", reversal.reason());
  }

  @Test
  void writeOffRequiresApprovalAndFullOutstanding() {
    Receivable r = Receivable.create(1L, 10L, "AR-1", 300L, 200L, 100L,
        "RENT", DUE, new BigDecimal("500.00"), NOW);
    WriteOffRequest req = WriteOffRequest.create(2L, 10L, 1L, new BigDecimal("500.00"), "bad debt", 9L, NOW);
    assertThrows(BusinessException.class, () -> req.applyTo(r, NOW));
    req.approve(8L);
    req.applyTo(r, NOW);
    assertEquals(ReceivableStatus.WRITTEN_OFF, r.status);
    assertEquals("APPLIED", req.status.name());
  }

  @Test
  void securityDepositLifecycleKeepsAvailableBalanceInvariant() {
    SecurityDepositAccount account = SecurityDepositAccount.create(1L, 10L, 200L, 300L, "CNY", new BigDecimal("1000.00"));
    account.receive(new BigDecimal("500.00"));
    assertEquals(SecurityDepositStatus.PARTIALLY_PAID, account.status);
    account.receive(new BigDecimal("500.00"));
    assertEquals(SecurityDepositStatus.PAID, account.status);
    account.deduct(new BigDecimal("200.00"));
    assertEquals(new BigDecimal("800.00"), account.availableBalance);
    assertEquals(SecurityDepositStatus.PARTIALLY_DEDUCTED, account.status);
    account.startRefund(new BigDecimal("800.00"));
    account.completeRefund(new BigDecimal("800.00"));
    account.closeZeroBalance();
    assertEquals(SecurityDepositStatus.CLOSED, account.status);
    account.assertInvariant();
  }

  @Test
  void unidentifiedCollectionFollowsSpecStateMachine() {
    UnidentifiedCollection u = UnidentifiedCollection.create(
        1L, 10L, "BANK", 901L, "Acme", "CNY", new BigDecimal("3000.00"), NOW);
    u.proposeMatch();
    assertEquals(UnidentifiedCollectionStatus.MATCH_CANDIDATE, u.status);
    u.submitClaim();
    assertEquals(UnidentifiedCollectionStatus.CLAIM_PENDING_APPROVAL, u.status);
    u.claim(300L, 200L, 55L, 9L, "matched", NOW);
    assertEquals(UnidentifiedCollectionStatus.CLAIMED, u.status);
    assertEquals(55L, u.resultingCollectionId);
    u.close();
    assertEquals(UnidentifiedCollectionStatus.CLOSED, u.status);
    assertThrows(BusinessException.class, () -> u.reopen("mistake"));
  }

  @Test
  void refundReservationKeepsReservedOnUnknownAndValidatesConfirm() {
    RefundAmountReservation r = RefundAmountReservation.reserve(1L, 10L, "RR-1", "req-1",
        500L, 501L, 300L, "CNY", new BigDecimal("300.00"), new BigDecimal("300.00"), NOW,
        List.of(new RefundReservationTarget("ALLOCATION", 77L, new BigDecimal("300.00"))));
    r.keepReservedOnUnknown();
    assertEquals(RefundReservationStatus.RESERVED, r.status);
    assertThrows(BusinessException.class, () -> r.confirm(new BigDecimal("300.01")));
    r.confirm(new BigDecimal("200.00"));
    assertEquals(RefundReservationStatus.CONFIRMED, r.status);
    assertEquals(new BigDecimal("200.00"), r.confirmedAmount);
  }

  @Test
  void accountingEntryMustBalanceAndReconciliationFlagsCentMismatch() {
    AccountingEntry entry = AccountingEntry.createDraft(1L, 10L, "JE-1", "ALLOCATION", 77L,
        "POST", NOW, LocalDate.of(2026, 12, 20), "allocation");
    entry.addLine(new AccountingLine(1L, "1002_BANK", AccountingDirection.DEBIT, new BigDecimal("100.00"), "CNY"));
    entry.addLine(new AccountingLine(2L, "1122_AR", AccountingDirection.CREDIT, new BigDecimal("99.99"), "CNY"));
    assertThrows(BusinessException.class, entry::post);
    entry.lines.clear();
    entry.addLine(new AccountingLine(1L, "1002_BANK", AccountingDirection.DEBIT, new BigDecimal("100.00"), "CNY"));
    entry.addLine(new AccountingLine(2L, "1122_AR", AccountingDirection.CREDIT, new BigDecimal("100.00"), "CNY"));
    entry.post();
    assertEquals(AccountingEntry.Status.POSTED, entry.status);
    assertFalse(ReconciliationPolicy.isMismatch(new BigDecimal("100.00"), new BigDecimal("100.00")));
    assertTrue(ReconciliationPolicy.isMismatch(new BigDecimal("100.00"), new BigDecimal("99.99")));
    assertEquals("AMOUNT_MISMATCH", ReconciliationPolicy.classify(new BigDecimal("100.00"), new BigDecimal("99.99")));
  }

  @Test
  void reconciliationBatchMarksMismatchWhenExceptionsExist() {
    ReconciliationBatch batch = ReconciliationBatch.start(1L, 10L, "RB-1", "WECHAT", DUE, NOW);
    batch.complete(10, 10, 9, 1, NOW);
    assertEquals("MISMATCHED", batch.status.name());
  }

  @Test
  void dunningPromiseCustomerAdvanceAndMoneyValueObject() {
    DunningCase d = DunningCase.open(1L, 10L, 100L, 300L, NOW);
    d.startProgress(9L, NOW);
    d.recordPromise(new BigDecimal("500.00"), LocalDate.of(2026, 12, 31));
    d.escalate();
    assertEquals(2, d.dunningLevel);
    d.close();
    PromiseToPay p = PromiseToPay.create(2L, 10L, 1L, new BigDecimal("500.00"), LocalDate.of(2026, 12, 31), NOW);
    p.markKept();
    CustomerAdvance advance = CustomerAdvance.create(3L, 10L, 300L, 500L, "CNY", new BigDecimal("200.00"));
    advance.use(new BigDecimal("50.00"));
    assertEquals(new BigDecimal("150.00"), advance.availableAmount);
    advance.reverseUse(new BigDecimal("50.00"));
    assertEquals(new BigDecimal("200.00"), advance.availableAmount);
    assertEquals(new BigDecimal("5.00"), Money.positive(new BigDecimal("5")).amount());
    assertThrows(BusinessException.class, () -> Money.positive(new BigDecimal("1.001")));
  }

  @Test
  void overdueSpecificationAndDepositDomainServiceSettlement() {
    Receivable overdue = Receivable.create(1L, 10L, "AR-1", 300L, 200L, 100L,
        "RENT", DUE, new BigDecimal("100.00"), NOW);
    assertTrue(new ReceivableOverdueSpecification(LocalDate.of(2026, 12, 20)).isSatisfiedBy(overdue));
    assertFalse(new ReceivableOverdueSpecification(DUE).isSatisfiedBy(overdue));

    SecurityDepositAccount account = SecurityDepositAccount.create(2L, 10L, 200L, 300L, "CNY", new BigDecimal("1000.00"));
    account.receive(new BigDecimal("1000.00"));
    FinanceDomainService service = new FinanceDomainService();
    service.settleDeposit(account, new BigDecimal("100.00"), true, NOW);
    assertEquals(SecurityDepositStatus.CLOSED, account.status);
    assertEquals(new BigDecimal("100.00"), account.deductedAmount);
    assertEquals(new BigDecimal("900.00"), account.refundedAmount);
  }
}
