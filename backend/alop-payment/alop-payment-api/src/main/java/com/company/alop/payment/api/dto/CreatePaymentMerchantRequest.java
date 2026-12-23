package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.PaymentChannel;
import java.time.Instant;

public record CreatePaymentMerchantRequest(
    PaymentChannel channel, MerchantMode merchantMode, String merchantId, String appId,
    String credentialRef, String certificateRef, Instant effectiveFrom, Instant effectiveTo) {
  public CreatePaymentMerchantRequest {
    if (channel == null || merchantMode == null || merchantId == null || credentialRef == null
        || effectiveFrom == null || credentialRef.isBlank()) {
      throw new IllegalArgumentException("merchant metadata and credential reference are required");
    }
  }
}
