package cc.ivera.alop.payment.domain.paymenttransaction;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.api.enums.PaymentTransactionStatus;
import cc.ivera.alop.payment.api.enums.StatusSource;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.model.PaymentDomainException;
import java.time.Instant;

public record PaymentTransaction(
    long id, long tenantId, long paymentOrderId, long attemptId, PaymentChannel channel,
    String providerMerchantId, String providerAppId, String channelTradeNo,
    Money amount, PaymentTransactionStatus status, Instant occurredAt, StatusSource statusSource) {
  public PaymentTransaction {
    if (id <= 0 || tenantId <= 0 || paymentOrderId <= 0 || attemptId <= 0 || channel == null
        || providerMerchantId == null || providerMerchantId.isBlank() || channelTradeNo == null
        || channelTradeNo.isBlank() || amount == null || occurredAt == null
        || status != PaymentTransactionStatus.SUCCESS || statusSource == null) {
      throw new IllegalArgumentException("verified payment transaction fields are required");
    }
  }

  public void requireOrder(long expectedTenantId, long expectedOrderId) {
    if (tenantId != expectedTenantId || paymentOrderId != expectedOrderId) {
      throw new PaymentDomainException("PAYMENT_TENANT_OR_ORDER_MISMATCH", "transaction does not belong to order");
    }
  }
}
