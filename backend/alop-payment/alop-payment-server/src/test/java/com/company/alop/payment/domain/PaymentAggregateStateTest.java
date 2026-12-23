package com.company.alop.payment.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.payment.domain.callback.PaymentCallbackSpecification;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.specification.RefundAmountSpecification;
import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.RefundOrderStatus;
import com.company.alop.payment.api.enums.MerchantMode;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentAggregateStateTest {

  @Test
  void unknownAttemptBlocksCreatingAnotherAttempt() {
    PaymentOrder order = order();
    PaymentAttempt first = attempt(101L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM);
    order.startAttempt(first);
    first.providerUnknown(Instant.parse("2026-01-01T00:01:00Z"));

    assertEquals(PaymentAttemptStatus.UNKNOWN, first.status());
    assertThrows(PaymentDomainException.class,
        () -> order.startAttempt(attempt(102L, PaymentChannel.ALIPAY, PaymentMethod.ALIPAY_APP)));
  }

  @Test
  void failedAttemptAllowsAnotherChannelButSuccessOrderDoesNot() {
    PaymentOrder order = order();
    PaymentAttempt first = attempt(101L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM);
    order.startAttempt(first);
    first.providerFailed();
    PaymentAttempt second = attempt(102L, PaymentChannel.ALIPAY, PaymentMethod.ALIPAY_APP);
    order.startAttempt(second);
    assertEquals(PaymentAttemptStatus.INITIATED, second.status());
    second.providerPrepayCreated();
    second.clientLaunched();

    order.succeed(PaymentOrder.confirmedTransaction(order, second, "trade-1", Instant.now()), false);
    assertThrows(PaymentDomainException.class,
        () -> order.startAttempt(attempt(103L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM)));
  }

  @Test
  void callbackRequiresTrustedTenantMerchantAndExactMoney() {
    PaymentOrder order = order();
    TenantPaymentMerchant merchant = TenantPaymentMerchant.active(
        7L, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT,
        "merchant-a", "app-a", "secret://merchant-a", Instant.MIN, null);

    assertThrows(PaymentDomainException.class, () -> PaymentCallbackSpecification.verify(
        order, merchant, 8L, "merchant-a", "app-a", new BigDecimal("100.00"), "CNY"));
    assertThrows(PaymentDomainException.class, () -> PaymentCallbackSpecification.verify(
        order, merchant, 7L, "merchant-a", "app-a", new BigDecimal("99.99"), "CNY"));
    PaymentCallbackSpecification.verify(
        order, merchant, 7L, "merchant-a", "app-a", new BigDecimal("100.00"), "CNY");
  }

  @Test
  void refundUnknownKeepsReservationAndConcurrentReservationsCannotExceedPaid() {
    RefundOrder refund = RefundOrder.draft(
        7L, 11L, 12L, new Money(new BigDecimal("60.00"), "CNY"), "reason");
    refund.submit("reservation-1", false);
    refund.sendToProvider();
    refund.providerUnknown(Instant.parse("2026-01-01T00:01:00Z"));
    assertEquals(RefundOrderStatus.UNKNOWN, refund.status());
    assertEquals("reservation-1", refund.refundReservationId());

    assertThrows(PaymentDomainException.class, () -> RefundAmountSpecification.requireWithinPaid(
        new Money(new BigDecimal("100.00"), "CNY"),
        new Money(new BigDecimal("30.00"), "CNY"),
        new Money(new BigDecimal("60.00"), "CNY"),
        new Money(new BigDecimal("20.01"), "CNY")));
  }

  private static PaymentOrder order() {
    return PaymentOrder.create(
        7L, "PAY-1", 99L, PaymentScene.RECEIVABLE_PAYMENT,
        new Money(new BigDecimal("100.00"), "CNY"), Instant.parse("2026-01-02T00:00:00Z"));
  }

  private static PaymentAttempt attempt(long id, PaymentChannel channel, PaymentMethod method) {
    return PaymentAttempt.initiated(
        id, 7L, "PAY-1", channel, method, 1L, "secret://merchant-a", "preq-" + id,
        Instant.parse("2026-01-02T00:00:00Z"));
  }
}
