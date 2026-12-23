package com.company.alop.payment.domain.paymenttransaction;

import com.company.alop.payment.api.enums.ProviderResultType;
import com.company.alop.payment.api.enums.PaymentChannel;
import java.time.Instant;

public record PaymentChannelRequest(
    long tenantId, String requestNo, String operationType, String businessType, long businessId,
    PaymentChannel channel, long merchantConfigId, String providerRequestId,
    String requestHash, String responseHash, Integer httpStatus, ProviderResultType resultType,
    String providerCode, long durationMs, Instant createdAt) {
  public PaymentChannelRequest {
    if (tenantId <= 0 || requestNo == null || requestNo.isBlank() || operationType == null
        || businessType == null || businessId <= 0 || channel == null || merchantConfigId <= 0
        || resultType == null || durationMs < 0 || createdAt == null) {
      throw new IllegalArgumentException("payment channel request audit fields are required");
    }
  }
}
