package com.company.alop.ap.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.api.enums.SupplierStatus;
import com.company.alop.ap.api.enums.SupplierType;
import com.company.alop.ap.domain.approval.ApprovalDecision;
import com.company.alop.ap.domain.approval.PaymentRequestApproval;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.domain.payouttransaction.PayoutChannelRequest;
import com.company.alop.ap.domain.payouttransaction.PayoutTransaction;
import com.company.alop.ap.domain.policy.PayableAgingPolicy;
import com.company.alop.ap.domain.policy.PayoutReservationPolicy;
import com.company.alop.ap.domain.policy.PayoutRetryBackoffPolicy;
import com.company.alop.ap.domain.policy.SourceIsolationPolicy;
import com.company.alop.ap.domain.service.PayableClosureService;
import com.company.alop.ap.domain.service.PayableSourceKey;
import com.company.alop.ap.domain.service.PayoutExecutionDomainService;
import com.company.alop.ap.domain.supplier.Supplier;
import com.company.alop.ap.domain.supplier.SupplierBankAccount;
import com.company.alop.ap.domain.supplierinvoice.SupplierInvoice;
import com.company.alop.ap.domain.supplierinvoice.SupplierInvoiceStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ApDomainModulesTest {
  private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");

  @Test
  void supplierEnforcesTokenizedBankAccountAndLifecycle() {
    ApDomainException plaintextErr = assertThrows(
        ApDomainException.class,
        () -> new SupplierBankAccount("BOC", "6222021234567890123", "hash-1"));
    assertEquals("AP_BANK_ACCOUNT_FORBIDDEN", plaintextErr.code());

    SupplierBankAccount bank = new SupplierBankAccount("BOC", "enc://v1/abc", "sha256:def");
    Supplier supplier = Supplier.create(
        1L, 10L, "SUP-001", "CleanCo", SupplierType.VENDOR, "TAX-1", bank, NOW);
    assertEquals(SupplierStatus.ACTIVE, supplier.status());
    assertEquals("SUP-001", supplier.supplierNo());

    supplier.deactivate(NOW.plusSeconds(10));
    assertEquals(SupplierStatus.INACTIVE, supplier.status());
    assertThrows(ApDomainException.class, supplier::requireActive);
    assertThrows(ApDomainException.class, () -> supplier.deactivate(NOW.plusSeconds(20)));

    supplier.activate(NOW.plusSeconds(30));
    assertEquals(SupplierStatus.ACTIVE, supplier.status());
    supplier.rename("CleanCo Pro", NOW.plusSeconds(40));
    assertEquals("CleanCo Pro", supplier.supplierName());
    assertEquals(3, supplier.version());
  }

  @Test
  void supplierInvoicePreventsDuplicatePayableLinkage() {
    SupplierInvoice invoice = SupplierInvoice.receive(
        10L, 1L, "INV-100", 20L, Money.of("CNY", "200.00"), LocalDate.of(2026, 12, 31), NOW);
    assertEquals(SupplierInvoiceStatus.RECEIVED, invoice.status());
    assertThrows(ApDomainException.class, () -> invoice.linkPayable(99L, NOW));

    invoice.verify(NOW.plusSeconds(5));
    invoice.linkPayable(99L, NOW.plusSeconds(10));
    assertEquals(SupplierInvoiceStatus.PAYABLE_CREATED, invoice.status());
    assertEquals(99L, invoice.payableId());

    ApDomainException dupErr = assertThrows(
        ApDomainException.class, () -> invoice.linkPayable(100L, NOW.plusSeconds(15)));
    assertEquals("AP_PAYABLE_ALREADY_CONSUMED", dupErr.code());
    assertThrows(ApDomainException.class, () -> invoice.reject("late", NOW.plusSeconds(20)));
  }

  @Test
  void approvalAndPayoutFactRecordsExposeIdempotencyKeys() {
    PaymentRequestApproval approval = new PaymentRequestApproval(
        1L, 10L, 50L, "wf-1", "dec-1", 99L, ApprovalDecision.APPROVED, "ok", NOW);
    assertTrue(approval.isApproved());
    assertEquals("50:dec-1", approval.idempotencyKey());

    PayoutTransaction tx = new PayoutTransaction(
        2L, 10L, "PO-1", 50L, "BANK", "MCH-1", "TR-1", Money.of("CNY", "100.00"), false, NOW);
    assertEquals("BANK:MCH-1:TR-1", tx.providerUniqueKey());

    PayoutChannelRequest req = new PayoutChannelRequest(
        3L, 10L, "PO-1", PayoutChannelRequest.RequestType.QUERY, "BANK", "PR-1", "UNKNOWN", NOW);
    assertEquals(PayoutChannelRequest.RequestType.QUERY, req.requestType());
  }

  @Test
  void policiesEnforceArApSeparationAgingReservationAndBackoff() {
    SourceIsolationPolicy isolation = new SourceIsolationPolicy();
    assertEquals("OWNER_SETTLEMENT", isolation.validateAndNormalizeSourceType("owner_settlement"));
    ApDomainException arErr = assertThrows(
        ApDomainException.class, () -> isolation.validateAndNormalizeSourceType("CUSTOMER_AR"));
    assertEquals("AP_AR_SEPARATION_VIOLATION", arErr.code());

    PayableSourceKey key = new PayableSourceKey(1L, "utility", 77L);
    assertEquals("UTILITY", key.sourceType());

    PayableAgingPolicy aging = new PayableAgingPolicy();
    LocalDate asOf = LocalDate.of(2026, 12, 23);
    assertEquals(PayableAgingPolicy.Bucket.CURRENT, aging.classify(asOf, asOf));
    assertEquals(PayableAgingPolicy.Bucket.DAYS_1_30, aging.classify(asOf.minusDays(15), asOf));
    assertEquals(PayableAgingPolicy.Bucket.DAYS_31_60, aging.classify(asOf.minusDays(45), asOf));
    assertEquals(PayableAgingPolicy.Bucket.DAYS_61_90, aging.classify(asOf.minusDays(75), asOf));
    assertEquals(PayableAgingPolicy.Bucket.OVER_90, aging.classify(asOf.minusDays(120), asOf));

    PayoutReservationPolicy reservation = new PayoutReservationPolicy();
    assertEquals(PayoutReservationPolicy.Action.KEEP, reservation.decide(PayoutStatus.UNKNOWN));
    assertEquals(PayoutReservationPolicy.Action.CONFIRM, reservation.decide(PayoutStatus.SUCCESS));
    assertEquals(PayoutReservationPolicy.Action.RELEASE, reservation.decide(PayoutStatus.FAILED));
    assertFalse(reservation.canSwitchChannel(PayoutStatus.UNKNOWN));
    assertFalse(reservation.canStartNewAttempt(PayoutStatus.UNKNOWN));
    assertTrue(reservation.canStartNewAttempt(PayoutStatus.FAILED));

    PayoutRetryBackoffPolicy backoff = new PayoutRetryBackoffPolicy(3, Duration.ofSeconds(10), Duration.ofSeconds(30));
    assertEquals(Duration.ofSeconds(10), backoff.nextDelay(1));
    assertEquals(Duration.ofSeconds(20), backoff.nextDelay(2));
    assertEquals(Duration.ofSeconds(30), backoff.nextDelay(5));
    assertFalse(backoff.shouldEscalateToManual(2));
    assertTrue(backoff.shouldEscalateToManual(3));
  }

  @Test
  void closureAndPayoutExecutionDomainServicesEnforceInvariants() {
    PayableClosureService closure = new PayableClosureService();
    Payable payable = Payable.open(
        1L, 10L, "AP-1", 20L, "SUPPLIER_INVOICE", 100L,
        Money.of("CNY", "50.00"), LocalDate.of(2026, 12, 30));
    assertFalse(closure.isPayableClosed(payable, false, false));

    PaymentRequest request = PaymentRequest.draft(
        10L, 10L, "PR-1", 20L, Money.of("CNY", "50.00"),
        List.of(new PaymentRequestItem(1L, Money.of("CNY", "50.00"))));
    PayableAvailability avail = new PayableAvailability(
        1L, 20L, Money.of("CNY", "50.00"), PayableStatus.OPEN);
    request.submit(List.of(avail), Set.of());
    request.approve("wf-10");
    request.beginProcessing(List.of(avail));

    PayoutExecutionDomainService exec = new PayoutExecutionDomainService();
    ApDomainException mismatch = assertThrows(
        ApDomainException.class, () -> exec.ensureExactAmountMatch(request, Money.of("CNY", "49.99")));
    assertEquals("AP_AMOUNT_MISMATCH", mismatch.code());

    PayoutOrder order = PayoutOrder.initiated("PO-1", 10L, "BANK", "PRV-1", Money.of("CNY", "50.00"));
    order.startProcessing();
    order.markUnknown(NOW);
    assertThrows(ApDomainException.class, () -> exec.ensureChannelSwitchAllowed(order, "ALIPAY"));
    order.resolveSuccess("TR-1", NOW.plusSeconds(10));

    PayoutTransaction tx = exec.applyConfirmedPayout(
        999L, request, order, Map.of(1L, payable), "MCH-1", "TR-1", NOW.plusSeconds(10));
    assertEquals(PayableStatus.PAID, payable.status());
    assertTrue(closure.isPayableClosed(payable, false, false));
    assertFalse(closure.isPayableClosed(payable, true, false));
    assertEquals("BANK:MCH-1:TR-1", tx.providerUniqueKey());
  }
}
