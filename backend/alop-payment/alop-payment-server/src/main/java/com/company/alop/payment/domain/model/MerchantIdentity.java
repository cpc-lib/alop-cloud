package com.company.alop.payment.domain.model;

public record MerchantIdentity(String merchantId, String appId) {
  public MerchantIdentity {
    if (merchantId == null || merchantId.isBlank()) throw new IllegalArgumentException("merchantId is required");
    merchantId = merchantId.trim();
    appId = appId == null ? null : appId.trim();
  }
}
