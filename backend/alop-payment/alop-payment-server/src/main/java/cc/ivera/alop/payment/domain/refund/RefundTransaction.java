package cc.ivera.alop.payment.domain.refund;

import cc.ivera.alop.payment.api.enums.PaymentChannel;
import cc.ivera.alop.payment.domain.model.Money;
import java.time.Instant;

public record RefundTransaction(
    long id, long tenantId, long refundOrderId, PaymentChannel channel,
    long merchantConfigId, String providerRefundNo, Money amount, Instant occurredAt) {
  public RefundTransaction {
    if (id <= 0 || tenantId <= 0 || refundOrderId <= 0 || channel == null || merchantConfigId <= 0
        || providerRefundNo == null || providerRefundNo.isBlank() || amount == null || amount.isZero()
        || occurredAt == null) {
      throw new IllegalArgumentException("refund transaction fields are required");
    }
  }
}
