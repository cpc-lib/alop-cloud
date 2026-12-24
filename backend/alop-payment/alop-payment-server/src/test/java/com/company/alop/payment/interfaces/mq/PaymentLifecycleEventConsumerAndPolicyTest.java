package com.company.alop.payment.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.api.event.PaymentClosedEvent;
import com.company.alop.payment.api.event.PaymentEventEnvelope;
import com.company.alop.payment.api.event.PaymentEventType;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.policy.RefundApprovalPolicy;
import com.company.alop.payment.domain.policy.UnknownPaymentRetryPolicy;
import com.company.alop.payment.domain.repository.PaymentOrderRepository;
import com.company.alop.payment.domain.service.PaymentDomainService;
import com.company.alop.payment.infrastructure.mq.PaymentEventFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PaymentLifecycleEventConsumerAndPolicyTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void unknownRetryPolicyBacksOffAndEscalatesToManual() {
    UnknownPaymentRetryPolicy policy = new UnknownPaymentRetryPolicy();
    UnknownPaymentRetryPolicy.QuerySchedule first = policy.nextSchedule(NOW, 0, NOW.plusSeconds(1));
    assertTrue(first.queryProvider());
    assertFalse(first.escalateManual());

    UnknownPaymentRetryPolicy.QuerySchedule escalated = policy.nextSchedule(NOW, 8, NOW.plusSeconds(10));
    assertFalse(escalated.queryProvider());
    assertTrue(escalated.escalateManual());
    assertEquals("WAITING_MANUAL", escalated.action());
  }

  @Test
  void refundApprovalPolicyRequiresApprovalForDepositsAndHighAmounts() {
    RefundApprovalPolicy policy = RefundApprovalPolicy.defaultCnyPolicy();
    assertTrue(policy.requiresApproval(PaymentScene.RESERVATION_DEPOSIT, new Money(new BigDecimal("10.00"), "CNY")));
    assertTrue(policy.requiresApproval(PaymentScene.SECURITY_DEPOSIT, new Money(new BigDecimal("10.00"), "CNY")));
    assertFalse(policy.requiresApproval(PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("100.00"), "CNY")));
    assertTrue(policy.requiresApproval(PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("600.00"), "CNY")));
  }

  @Test
  void consumerClosesUnpaidOrderAndDoesNotRollbackSucceededOrder() {
    PaymentOrder unpaid = PaymentOrder.create(1L, 1L, "PAY-UNPAID", 10L,
        PaymentScene.RESERVATION_DEPOSIT, new Money(new BigDecimal("100.00"), "CNY"), NOW.plusSeconds(600));
    PaymentOrder paid = PaymentOrder.create(2L, 1L, "PAY-PAID", 10L,
        PaymentScene.RESERVATION_DEPOSIT, new Money(new BigDecimal("100.00"), "CNY"), NOW.plusSeconds(600));
    PaymentAttempt attempt = PaymentAttempt.initiated(
        20L, 1L, "PAY-PAID", PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        1L, "secret://payment/w", "REQ-P", NOW.plusSeconds(600));
    paid.startAttempt(attempt);
    attempt.providerPrepayCreated();
    attempt.clientLaunched();
    paid.succeed(new PaymentTransaction(
        30L, 1L, paid.id(), attempt.id(), PaymentChannel.WECHAT, "1900001234", "wx123",
        "TRD-PAID", paid.amount(), PaymentTransactionStatus.SUCCESS, NOW, StatusSource.CALLBACK), false);

    PaymentOrderRepository repo = new PaymentOrderRepository() {
      @Override public Optional<PaymentOrder> findByTenantAndPaymentNo(long tenantId, String paymentNo) {
        if ("PAY-UNPAID".equals(paymentNo)) return Optional.of(unpaid);
        if ("PAY-PAID".equals(paymentNo)) return Optional.of(paid);
        return Optional.empty();
      }
      @Override public Optional<PaymentOrder> findByPaymentNoGlobally(String paymentNo) { return Optional.empty(); }
      @Override public Optional<PaymentOrder> findById(long tenantId, long paymentOrderId) { return Optional.empty(); }
      @Override public List<PaymentOrder> findUnknownOrders(int limit) { return List.of(); }
      @Override public boolean saveNew(PaymentOrder o, String c, String k) { return true; }
      @Override public boolean updateStatusWithVersion(PaymentOrder o, int v) { return true; }
    };

    PaymentLifecycleEventConsumer consumer = new PaymentLifecycleEventConsumer(repo, new PaymentDomainService());
    assertEquals(PaymentLifecycleEventConsumer.HandlingResult.CLOSED,
        consumer.onReservationExpired(1L, "PAY-UNPAID"));
    assertEquals(PaymentOrderStatus.CLOSED, unpaid.status());

    assertEquals(PaymentLifecycleEventConsumer.HandlingResult.ORPHAN_PAYMENT_MANUAL_REQUIRED,
        consumer.onReservationExpired(1L, "PAY-PAID"));
    assertEquals(PaymentOrderStatus.SUCCESS, paid.status());

    PaymentEventFactory factory = new PaymentEventFactory();
    PaymentEventEnvelope<PaymentClosedEvent> env = factory.paymentClosed(
        1L, "PAY-UNPAID", 1L, "trace-1", NOW,
        new PaymentClosedEvent(1L, "PAY-UNPAID", NOW, "RESERVATION_EXPIRED"));
    assertEquals(PaymentEventType.PAYMENT_CLOSED.value(), env.eventType());
  }
}
