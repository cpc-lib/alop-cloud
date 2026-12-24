package com.company.alop.payment.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.payment.api.enums.BusinessType;
import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentOrderStatus;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.MerchantIdentity;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.model.PaymentDomainException;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentBusinessRelation;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentDomainServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void unknownAttemptBlocksNewChannelAttemptAndClose() {
    PaymentDomainService domainService = new PaymentDomainService();
    PaymentOrder order = PaymentOrder.create(100L, 1L, "PAY-001", 10L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("100.00"), "CNY"), NOW.plusSeconds(1800));
    TenantPaymentMerchant wechatMerchant = TenantPaymentMerchant.active(
        1L, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT, "1900001234", "wx123",
        "secret://payment/wechat/1", NOW.minusSeconds(60), null);
    TenantPaymentMerchant alipayMerchant = TenantPaymentMerchant.active(
        1L, PaymentChannel.ALIPAY, MerchantMode.TENANT_MERCHANT, "2088001234", "ali123",
        "secret://payment/alipay/1", NOW.minusSeconds(60), null);

    PaymentAttempt attempt = domainService.startNewAttempt(
        order, 200L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        wechatMerchant, "REQ-1", NOW.plusSeconds(900), NOW);
    attempt.providerUnknown(NOW);
    assertEquals(PaymentAttemptStatus.UNKNOWN, attempt.status());

    PaymentDomainException retryEx = assertThrows(PaymentDomainException.class, () ->
        domainService.startNewAttempt(order, 201L, PaymentChannel.ALIPAY, PaymentMethod.ALIPAY_APP,
            alipayMerchant, "REQ-2", NOW.plusSeconds(900), NOW));
    assertEquals("PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_RETRY", retryEx.code());

    PaymentDomainException closeEx = assertThrows(PaymentDomainException.class, () ->
        domainService.assertCloseAllowed(order, "USER_CANCEL"));
    assertEquals("PAYMENT_UNKNOWN_ATTEMPT_BLOCKS_CLOSE", closeEx.code());
  }

  @Test
  void merchantTenantMismatchIsRejected() {
    PaymentDomainService domainService = new PaymentDomainService();
    PaymentOrder order = PaymentOrder.create(100L, 1L, "PAY-002", 10L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("50.00"), "CNY"), NOW.plusSeconds(1800));
    TenantPaymentMerchant otherTenantMerchant = TenantPaymentMerchant.active(
        2L, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT, "1900009999", "wx999",
        "secret://payment/wechat/2", NOW.minusSeconds(60), null);

    PaymentDomainException ex = assertThrows(PaymentDomainException.class, () ->
        domainService.startNewAttempt(order, 202L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
            otherTenantMerchant, "REQ-3", NOW.plusSeconds(900), NOW));
    assertEquals("PAYMENT_MERCHANT_TENANT_MISMATCH", ex.code());
  }

  @Test
  void callbackDecisionMatrixCoversSuccessDuplicateConflictAndLateSuccess() {
    PaymentDomainService domainService = new PaymentDomainService();
    PaymentCallbackDomainService callbackService = new PaymentCallbackDomainService();
    PaymentOrder order = PaymentOrder.create(101L, 1L, "PAY-003", 10L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("200.00"), "CNY"), NOW.plusSeconds(1800));
    TenantPaymentMerchant merchant = TenantPaymentMerchant.active(
        1L, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT, "1900001234", "wx123",
        "secret://payment/wechat/1", NOW.minusSeconds(60), null);
    PaymentAttempt attempt = domainService.startNewAttempt(
        order, 300L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        merchant, "REQ-10", NOW.plusSeconds(900), NOW);
    attempt.providerPrepayCreated();
    attempt.clientLaunched();

    MerchantIdentity expected = merchant.identity();
    PaymentTransaction tx = new PaymentTransaction(
        400L, 1L, order.id(), attempt.id(), PaymentChannel.WECHAT, "1900001234", "wx123",
        "WX-TRADE-1", new Money(new BigDecimal("200.00"), "CNY"), PaymentTransactionStatus.SUCCESS,
        NOW, StatusSource.CALLBACK);

    assertThrows(PaymentDomainException.class, () ->
        callbackService.decideAndApply(order, expected, expected, tx, false));

    PaymentCallbackDomainService.CallbackDecision first =
        callbackService.decideAndApply(order, expected, expected, tx, true);
    assertEquals(PaymentCallbackDomainService.Outcome.SUCCEEDED, first.outcome());
    assertEquals(PaymentOrderStatus.SUCCESS, order.status());

    PaymentCallbackDomainService.CallbackDecision dup =
        callbackService.decideAndApply(order, expected, expected, tx, true);
    assertEquals(PaymentCallbackDomainService.Outcome.IDEMPOTENT_ACK, dup.outcome());

    PaymentTransaction conflictingTx = new PaymentTransaction(
        401L, 1L, order.id(), attempt.id(), PaymentChannel.WECHAT, "1900001234", "wx123",
        "WX-TRADE-OTHER", new Money(new BigDecimal("200.00"), "CNY"), PaymentTransactionStatus.SUCCESS,
        NOW, StatusSource.CALLBACK);
    PaymentDomainException conflict = assertThrows(PaymentDomainException.class, () ->
        callbackService.decideAndApply(order, expected, expected, conflictingTx, true));
    assertEquals("PAYMENT_DUPLICATE_TRADE_CONFLICT", conflict.code());

    // Late success on CLOSED order
    PaymentOrder closedOrder = PaymentOrder.create(102L, 1L, "PAY-004", 10L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("300.00"), "CNY"), NOW.plusSeconds(1800));
    PaymentAttempt closedAttempt = domainService.startNewAttempt(
        closedOrder, 301L, PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        merchant, "REQ-11", NOW.plusSeconds(900), NOW);
    closedAttempt.providerPrepayCreated();
    closedAttempt.clientLaunched();
    domainService.assertCloseAllowed(closedOrder, "EXPIRED");
    assertEquals(PaymentOrderStatus.CLOSED, closedOrder.status());

    closedOrder.recordLateSuccess(new PaymentTransaction(
        402L, 1L, closedOrder.id(), closedAttempt.id(), PaymentChannel.WECHAT, "1900001234", "wx123",
        "WX-TRADE-LATE", new Money(new BigDecimal("300.00"), "CNY"), PaymentTransactionStatus.SUCCESS,
        NOW, StatusSource.CALLBACK));
    assertEquals(PaymentOrderStatus.SUCCESS, closedOrder.status());
  }

  @Test
  void intentHashAndSumExpectedAmountAreDeterministic() {
    PaymentDomainService domainService = new PaymentDomainService();
    PaymentBusinessRelation r1 = new PaymentBusinessRelation(
        1L, 100L, BusinessType.RECEIVABLE, 10L, "R-10", "RENT", new Money(new BigDecimal("100.00"), "CNY"));
    PaymentBusinessRelation r2 = new PaymentBusinessRelation(
        1L, 100L, BusinessType.RECEIVABLE, 20L, "R-20", "FEE", new Money(new BigDecimal("50.00"), "CNY"));

    assertEquals(
        domainService.calculateIntentHash(1L, 9L, "CNY", List.of(r1, r2)),
        domainService.calculateIntentHash(1L, 9L, "CNY", List.of(r2, r1)));
    assertEquals(new Money(new BigDecimal("150.00"), "CNY"),
        domainService.sumExpectedAmount(List.of(r1, r2), "CNY"));
  }
}
