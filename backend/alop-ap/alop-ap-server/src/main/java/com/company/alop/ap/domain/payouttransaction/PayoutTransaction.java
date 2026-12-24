package com.company.alop.ap.domain.payouttransaction;

import com.company.alop.ap.domain.model.Money;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable confirmed payout fact owned by AP.
 * Unique key: {@code (channel, providerMerchantId, channelTradeNo)}.
 */
public record PayoutTransaction(
    long id,
    long tenantId,
    String payoutNo,
    long requestId,
    String channel,
    String providerMerchantId,
    String channelTradeNo,
    Money amount,
    boolean lateSuccess,
    Instant occurredAt) {
  public PayoutTransaction {
    if (id <= 0 || tenantId <= 0 || requestId <= 0
        || payoutNo == null || payoutNo.isBlank()
        || channel == null || channel.isBlank()
        || providerMerchantId == null || providerMerchantId.isBlank()
        || channelTradeNo == null || channelTradeNo.isBlank()
        || amount == null || !amount.isPositive()) {
      throw new IllegalArgumentException("payout transaction fields are required");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    payoutNo = payoutNo.trim();
    channel = channel.trim();
    providerMerchantId = providerMerchantId.trim();
    channelTradeNo = channelTradeNo.trim();
  }

  public String providerUniqueKey() {
    return channel + ":" + providerMerchantId + ":" + channelTradeNo;
  }
}
