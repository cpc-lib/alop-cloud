package com.company.alop.payment.infrastructure.persistence.converter;

import com.company.alop.payment.api.enums.BusinessType;
import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.MerchantStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.api.enums.PaymentTransactionStatus;
import com.company.alop.payment.api.enums.StatusSource;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.MerchantIdentity;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentBusinessRelation;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.domain.paymenttransaction.PaymentTransaction;
import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.refund.RefundTransaction;
import com.company.alop.payment.infrastructure.persistence.entity.PaymentAttemptEntity;
import com.company.alop.payment.infrastructure.persistence.entity.PaymentBusinessRelationEntity;
import com.company.alop.payment.infrastructure.persistence.entity.PaymentOrderEntity;
import com.company.alop.payment.infrastructure.persistence.entity.PaymentTransactionEntity;
import com.company.alop.payment.infrastructure.persistence.entity.RefundOrderEntity;
import com.company.alop.payment.infrastructure.persistence.entity.RefundTransactionEntity;
import com.company.alop.payment.infrastructure.persistence.entity.TenantPaymentMerchantEntity;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

/**
 * Bidirectional converters between MyBatis persistence entities and pure payment domain objects.
 */
public final class PaymentPersistenceConverter {

  private PaymentPersistenceConverter() {}

  public static PaymentOrder toDomain(PaymentOrderEntity entity, PaymentScene scene) {
    Instant expireAt = entity.expireAt() == null
        ? Instant.EPOCH
        : entity.expireAt().toInstant(ZoneOffset.UTC);
    return PaymentOrder.create(
        entity.id(),
        entity.tenantId(),
        entity.paymentNo(),
        entity.customerId(),
        scene != null ? scene : PaymentScene.RECEIVABLE_PAYMENT,
        new Money(entity.amount(), entity.currency()),
        expireAt);
  }

  public static PaymentOrderEntity toEntity(
      PaymentOrder order, String channel, String idempotencyKey, int version, Instant now) {
    LocalDateTime ts = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    return new PaymentOrderEntity(
        order.id(),
        order.tenantId(),
        order.paymentNo(),
        order.customerId(),
        channel,
        order.amount().currency(),
        order.amount().amount(),
        order.status().name(),
        LocalDateTime.ofInstant(order.expireAt(), ZoneOffset.UTC),
        idempotencyKey,
        version,
        ts,
        ts);
  }

  public static PaymentAttempt toDomain(
      PaymentAttemptEntity entity, String paymentOrderNo, String credentialRef) {
    return PaymentAttempt.initiated(
        entity.id(),
        entity.tenantId(),
        paymentOrderNo,
        PaymentChannel.valueOf(entity.channel().toUpperCase(Locale.ROOT)),
        PaymentMethod.valueOf(entity.paymentMethod().toUpperCase(Locale.ROOT)),
        entity.merchantConfigId(),
        credentialRef,
        entity.providerRequestNo(),
        entity.expireAt().toInstant(ZoneOffset.UTC));
  }

  public static PaymentBusinessRelation toDomain(
      PaymentBusinessRelationEntity entity, String currency) {
    return new PaymentBusinessRelation(
        entity.tenantId(),
        entity.paymentOrderId(),
        BusinessType.valueOf(entity.businessType().toUpperCase(Locale.ROOT)),
        entity.businessId(),
        null,
        null,
        new Money(entity.expectedAmount(), currency));
  }

  public static PaymentTransaction toDomain(
      PaymentTransactionEntity entity, long attemptId, String providerMerchantId, StatusSource source) {
    return new PaymentTransaction(
        entity.id(),
        entity.tenantId(),
        entity.paymentOrderId(),
        attemptId,
        PaymentChannel.valueOf(entity.channel().toUpperCase(Locale.ROOT)),
        providerMerchantId,
        null,
        entity.channelTradeNo(),
        new Money(entity.amount(), entity.currency()),
        PaymentTransactionStatus.SUCCESS,
        entity.occurredAt().toInstant(ZoneOffset.UTC),
        source != null ? source : StatusSource.QUERY);
  }

  public static RefundOrder toDomain(RefundOrderEntity entity, String currency) {
    return RefundOrder.draft(
        entity.tenantId(),
        entity.id(),
        entity.paymentOrderId(),
        new Money(entity.refundAmount(), currency),
        entity.reason());
  }

  public static RefundTransaction toDomain(
      RefundTransactionEntity entity, PaymentChannel channel, long merchantConfigId, String currency) {
    return new RefundTransaction(
        entity.id(),
        entity.tenantId(),
        entity.refundOrderId(),
        channel,
        merchantConfigId,
        entity.providerRefundNo(),
        new Money(entity.amount(), currency),
        entity.occurredAt().toInstant(ZoneOffset.UTC));
  }

  public static TenantPaymentMerchant toDomain(TenantPaymentMerchantEntity entity) {
    return new TenantPaymentMerchant(
        entity.id(),
        entity.tenantId(),
        PaymentChannel.valueOf(entity.channel().toUpperCase(Locale.ROOT)),
        MerchantMode.valueOf(entity.merchantMode().toUpperCase(Locale.ROOT)),
        new MerchantIdentity(entity.merchantId(), entity.appId()),
        entity.credentialRef() != null ? entity.credentialRef() : "secret://payment/masked",
        MerchantStatus.valueOf(entity.status().toUpperCase(Locale.ROOT)),
        entity.effectiveFrom().toInstant(ZoneOffset.UTC),
        entity.effectiveTo() == null ? null : entity.effectiveTo().toInstant(ZoneOffset.UTC));
  }

  public static TenantPaymentMerchantEntity toEntity(
      TenantPaymentMerchant merchant, String certificateRef, int priority) {
    return new TenantPaymentMerchantEntity(
        merchant.id(),
        merchant.tenantId(),
        merchant.channel().name(),
        merchant.merchantMode().name(),
        merchant.identity().merchantId(),
        merchant.identity().appId(),
        merchant.credentialRef(),
        certificateRef,
        merchant.status().name(),
        priority,
        LocalDateTime.ofInstant(merchant.effectiveFrom(), ZoneOffset.UTC),
        merchant.effectiveTo() == null ? null : LocalDateTime.ofInstant(merchant.effectiveTo(), ZoneOffset.UTC));
  }

  public static BigDecimal toBigDecimal(Object val) {
    if (val == null) {
      return BigDecimal.ZERO.setScale(2);
    }
    return val instanceof BigDecimal bd ? bd : new BigDecimal(String.valueOf(val));
  }
}
