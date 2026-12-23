package com.company.alop.ap.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.ap.api.dto.CreatePaymentRequest;
import com.company.alop.ap.api.dto.CreateSupplierRequest;
import com.company.alop.ap.api.dto.PaymentRequestItemDto;
import com.company.alop.ap.api.enums.SupplierType;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.payable.Payable;
import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import com.company.alop.ap.domain.paymentrequest.PaymentRequestItem;
import com.company.alop.ap.domain.payout.PayoutOrder;
import com.company.alop.ap.api.enums.PayableStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ApDomainTest {

  @Test
  void payableMaintainsMoneyInvariantAndFollowsCanonicalLifecycle() {
    Payable payable = Payable.open(
        1L, 10L, "AP-001", 20L, "OWNER_SETTLEMENT", 30L,
        Money.of("CNY", "100.00"), LocalDate.of(2026, 12, 20));

    payable.adjust(Money.of("CNY", "-10.00"));
    assertEquals(new BigDecimal("90.00"), payable.payableAmount().amount());
    assertEquals(new BigDecimal("90.00"), payable.outstandingAmount().amount());

    payable.recordPayout(Money.of("CNY", "40.00"));
    assertEquals(PayableStatus.PARTIALLY_PAID, payable.status());
    assertEquals(new BigDecimal("50.00"), payable.outstandingAmount().amount());

    payable.markOverdue(LocalDate.of(2026, 12, 21));
    assertEquals(PayableStatus.OVERDUE, payable.status());
    payable.recordPayout(Money.of("CNY", "50.00"));
    assertEquals(PayableStatus.PAID, payable.status());
    assertEquals(new BigDecimal("0.00"), payable.outstandingAmount().amount());
    assertThrows(ApDomainException.class, payable::cancel);
  }

  @Test
  void payableRejectsAdjustmentOrPayoutThatWouldMakeOutstandingNegative() {
    Payable payable = Payable.open(
        2L, 10L, "AP-002", 20L, "UTILITY", 31L,
        Money.of("CNY", "100.00"), LocalDate.of(2026, 12, 20));

    payable.recordPayout(Money.of("CNY", "60.00"));
    ApDomainException adjustmentError = assertThrows(
        ApDomainException.class, () -> payable.adjust(Money.of("CNY", "-50.00")));
    assertEquals("AP_PAYABLE_OUTSTANDING_NEGATIVE", adjustmentError.code());

    ApDomainException payoutError = assertThrows(
        ApDomainException.class, () -> payable.recordPayout(Money.of("CNY", "40.01")));
    assertEquals("AP_PAYOUT_EXCEEDS_OUTSTANDING", payoutError.code());
  }

  @Test
  void paymentRequestValidatesTotalsOutstandingAndActiveOverlapBeforeSubmission() {
    PaymentRequest request = PaymentRequest.draft(
        101L, 10L, "APR-101", 20L, Money.of("CNY", "80.00"),
        List.of(new PaymentRequestItem(501L, Money.of("CNY", "80.00"))));
    PayableAvailability payable = new PayableAvailability(
        501L, 20L, Money.of("CNY", "79.99"), PayableStatus.OPEN);

    ApDomainException amountError = assertThrows(
        ApDomainException.class, () -> request.submit(List.of(payable), Set.of()));
    assertEquals("AP_REQUEST_ITEM_EXCEEDS_OUTSTANDING", amountError.code());

    PaymentRequest overlapping = PaymentRequest.draft(
        102L, 10L, "APR-102", 20L, Money.of("CNY", "80.00"),
        List.of(new PaymentRequestItem(501L, Money.of("CNY", "80.00"))));
    ApDomainException overlapError = assertThrows(
        ApDomainException.class, () -> overlapping.submit(
            List.of(new PayableAvailability(501L, 20L, Money.of("CNY", "80.00"), PayableStatus.OPEN)),
            Set.of(501L)));
    assertEquals("AP_REQUEST_OVERLAPS_ACTIVE", overlapError.code());
  }

  @Test
  void paymentRequestRechecksBalanceAtExecutionAndResolvesUnknownOnlyByQuery() {
    PaymentRequest request = PaymentRequest.draft(
        103L, 10L, "APR-103", 20L, Money.of("CNY", "80.00"),
        List.of(new PaymentRequestItem(501L, Money.of("CNY", "80.00"))));
    PayableAvailability available = new PayableAvailability(
        501L, 20L, Money.of("CNY", "80.00"), PayableStatus.OPEN);
    request.submit(List.of(available), Set.of());
    request.approve("workflow-103");
    request.beginProcessing(List.of(available));
    request.markUnknown();
    assertEquals(com.company.alop.ap.api.enums.PaymentRequestStatus.UNKNOWN, request.status());
    assertThrows(ApDomainException.class, () -> request.approve("workflow-103"));
    request.resolveFailed();
    assertEquals(com.company.alop.ap.api.enums.PaymentRequestStatus.FAILED, request.status());
  }

  @Test
  void payoutUnknownKeepsReservationAndOnlyProviderQueryResolvesIt() {
    Instant now = Instant.parse("2026-12-21T00:00:00Z");
    PayoutOrder order = PayoutOrder.initiated(
        "PAYOUT-1", 103L, "BANK", "PROVIDER-1", Money.of("CNY", "80.00"));
    order.startProcessing();
    order.markUnknown(now);

    assertTrue(order.reservationHeld());
    assertThrows(ApDomainException.class, order::startProcessing);
    assertEquals(1, order.recordProviderQuery(now.plusSeconds(30)));
    order.resolveSuccess("BANK-1", now.plusSeconds(60));
    assertEquals(com.company.alop.ap.api.enums.PayoutStatus.SUCCESS, order.status());
    assertFalse(order.reservationHeld());
  }

  @Test
  void publicDtosNormalizeCurrencyAndKeepSupplierBankInputAsToken() {
    CreatePaymentRequest request = new CreatePaymentRequest(
        "cny", List.of(new PaymentRequestItemDto(501L, new BigDecimal("80.00"))), "rent");
    assertEquals("CNY", request.currency());
    assertEquals(new BigDecimal("80.00"), request.requestedAmount());

    CreateSupplierRequest supplier = new CreateSupplierRequest(
        "CleanCo", SupplierType.VENDOR, "TAX-1", "BOC", "token://bank-1");
    assertEquals(SupplierType.VENDOR, supplier.supplierType());
    assertEquals("token://bank-1", supplier.bankAccountToken());
}
}
