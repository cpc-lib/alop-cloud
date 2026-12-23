package com.company.alop.payment.domain.merchantconfig;

import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.MerchantStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.domain.model.MerchantIdentity;
import com.company.alop.payment.domain.model.PaymentDomainException;
import java.time.Instant;

public record TenantPaymentMerchant(
    long id, long tenantId, PaymentChannel channel, MerchantMode merchantMode,
    MerchantIdentity identity, String credentialRef, MerchantStatus status,
    Instant effectiveFrom, Instant effectiveTo) {
  public TenantPaymentMerchant {
    if (id <= 0 || tenantId <= 0 || channel == null || merchantMode == null || identity == null
        || credentialRef == null || credentialRef.isBlank() || status == null || effectiveFrom == null) {
      throw new IllegalArgumentException("merchant metadata is required");
    }
    if (credentialRef.contains("BEGIN ") || credentialRef.startsWith("sk_") || credentialRef.startsWith("key-")) {
      throw new IllegalArgumentException("credentialRef must be a SecretManager reference");
    }
  }

  public static TenantPaymentMerchant active(long tenantId, PaymentChannel channel, MerchantMode mode,
      String merchantId, String appId, String credentialRef, Instant effectiveFrom, Instant effectiveTo) {
    return new TenantPaymentMerchant(1L, tenantId, channel, mode,
        new MerchantIdentity(merchantId, appId), credentialRef, MerchantStatus.ACTIVE,
        effectiveFrom, effectiveTo);
  }

  public boolean effectiveAt(Instant now) {
    return status == MerchantStatus.ACTIVE && !now.isBefore(effectiveFrom)
        && (effectiveTo == null || now.isBefore(effectiveTo));
  }

  public void requireTenant(long trustedTenantId) {
    if (tenantId != trustedTenantId) {
      throw new PaymentDomainException("PAYMENT_MERCHANT_TENANT_MISMATCH", "merchant is not owned by tenant");
    }
  }

  public String maskedMerchantId() {
    String value = identity.merchantId();
    return value.length() <= 4 ? "****" : "****" + value.substring(value.length() - 4);
  }
}
