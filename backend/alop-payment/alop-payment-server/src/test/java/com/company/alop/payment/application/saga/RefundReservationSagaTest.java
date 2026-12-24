package com.company.alop.payment.application.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.api.enums.ProviderResultType;
import com.company.alop.payment.api.enums.RefundOrderStatus;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.policy.RefundApprovalPolicy;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.service.RefundDomainService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RefundReservationSagaTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  static final class RecordingFinancePort implements FinanceRefundReservationPort {
    final List<String> confirmed = new ArrayList<>();
    final List<String> released = new ArrayList<>();

    @Override
    public String reserveRefundAmount(long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
      return "RES-" + refundRequestId;
    }

    @Override
    public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {
      confirmed.add(reservationId);
    }

    @Override
    public void releaseRefundReservation(long tenantId, String reservationId, String reason) {
      released.add(reservationId);
    }
  }

  private PaymentOrder paidOrder(long id, String amount) {
    PaymentOrder order = PaymentOrder.create(id, 1L, "PAY-" + id, 10L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal(amount), "CNY"), NOW.plusSeconds(1800));
    TenantPaymentMerchant merchant = TenantPaymentMerchant.active(
        1L, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT, "1900001234", "wx123",
        "secret://payment/wechat/1", NOW.minusSeconds(60), null);
    PaymentAttempt attempt = PaymentAttempt.initiated(
        id + 100, 1L, order.paymentNo(), PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        merchant.id(), merchant.credentialRef(), "REQ-" + id, NOW.plusSeconds(900));
    order.startAttempt(attempt);
    attempt.providerPrepayCreated();
    attempt.clientLaunched();
    order.succeed(new PaymentTransaction(
        id + 200, 1L, order.id(), attempt.id(), PaymentChannel.WECHAT, "1900001234", "wx123",
        "TRD-" + id, order.amount(), PaymentTransactionStatus.SUCCESS, NOW, StatusSource.CALLBACK), false);
    return order;
  }

  @Test
  void unknownRefundOutcomeStrictlyKeepsFinanceReservation() {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = new RefundReservationSaga(port, new RefundDomainService(RefundApprovalPolicy.defaultCnyPolicy()));
    PaymentOrder order = paidOrder(10L, "1000.00");
    RefundOrder refund = RefundOrder.draft(1L, 50L, order.id(), new Money(new BigDecimal("200.00"), "CNY"), "partial");

    saga.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R1", PaymentScene.RECEIVABLE_PAYMENT);
    assertEquals(RefundOrderStatus.APPROVED, refund.status());
    refund.sendToProvider();

    RefundReservationSaga.OutcomeResult unknownResult =
        saga.handleProviderOutcome(order, refund, "RF-1", ProviderResultType.UNKNOWN, NOW);
    assertTrue(unknownResult.reservationKept());
    assertFalse(unknownResult.reservationReleased());
    assertFalse(unknownResult.reservationConfirmed());
    assertEquals(RefundOrderStatus.UNKNOWN, refund.status());
    assertTrue(port.released.isEmpty());
    assertTrue(port.confirmed.isEmpty());
  }

  @Test
  void successConfirmsReservationAndUpdatesPaymentOrderStatus() {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = new RefundReservationSaga(port, new RefundDomainService(RefundApprovalPolicy.defaultCnyPolicy()));
    PaymentOrder order = paidOrder(11L, "400.00");
    RefundOrder refund = RefundOrder.draft(1L, 51L, order.id(), new Money(new BigDecimal("400.00"), "CNY"), "full");

    saga.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R2", PaymentScene.RECEIVABLE_PAYMENT);
    refund.sendToProvider();

    RefundReservationSaga.OutcomeResult result =
        saga.handleProviderOutcome(order, refund, "RF-2", ProviderResultType.SUCCESS, NOW);
    assertTrue(result.reservationConfirmed());
    assertEquals(List.of("RES-R2"), port.confirmed);
    assertEquals(RefundOrderStatus.SUCCESS, refund.status());
    assertEquals(PaymentOrderStatus.REFUNDED, order.status());
  }

  @Test
  void failedAndExceededRefundsReleaseReservation() {
    RecordingFinancePort port = new RecordingFinancePort();
    RefundReservationSaga saga = new RefundReservationSaga(port, new RefundDomainService(RefundApprovalPolicy.defaultCnyPolicy()));
    PaymentOrder order = paidOrder(12L, "300.00");
    RefundOrder refund = RefundOrder.draft(1L, 52L, order.id(), new Money(new BigDecimal("100.00"), "CNY"), "fail");

    saga.reserveAndSubmit(order, refund, new Money(BigDecimal.ZERO, "CNY"), "R3", PaymentScene.RECEIVABLE_PAYMENT);
    refund.sendToProvider();
    RefundReservationSaga.OutcomeResult failResult =
        saga.handleProviderOutcome(order, refund, "RF-3", ProviderResultType.FAILED, NOW);
    assertTrue(failResult.reservationReleased());
    assertEquals(List.of("RES-R3"), port.released);

    RefundOrder overRefund = RefundOrder.draft(1L, 53L, order.id(), new Money(new BigDecimal("301.00"), "CNY"), "over");
    assertThrows(PaymentDomainException.class, () ->
        saga.reserveAndSubmit(order, overRefund, new Money(BigDecimal.ZERO, "CNY"), "R4", PaymentScene.RECEIVABLE_PAYMENT));
    assertEquals(List.of("RES-R3", "RES-R4"), port.released);
  }
}
