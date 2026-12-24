package com.company.alop.invoice.domain.providerconfig;

import java.time.Instant;
import java.util.Locale;

/**
 * Multi-tenant e-invoice provider configuration (mirrors {@code TenantPaymentMerchant}).
 *
 * <p>Supports:
 * <ul>
 *   <li>{@code ISV_OAUTH}: platform global appKey/appSecret + per-tenant OAuth2 {@code tokenRef} bound to {@code salerTaxNum} ({@code userTax}).</li>
 *   <li>{@code TENANT_DIRECT}: tenant-owned appKey, {@code credentialRef}, and isolated {@code callbackSecretRef}.</li>
 * </ul>
 */
public record TenantInvoiceProviderConfig(
    long id,
    long tenantId,
    String providerCode,
    String authMode,
    String salerTaxNum,
    String salerName,
    String appKey,
    String credentialRef,
    String tokenRef,
    String callbackSecretRef,
    String defaultClerk,
    String status,
    Instant effectiveFrom,
    Instant effectiveTo) {

  public static final String PROVIDER_NUONUO = "NUONUO";
  public static final String AUTH_ISV_OAUTH = "ISV_OAUTH";
  public static final String AUTH_TENANT_DIRECT = "TENANT_DIRECT";
  public static final String STATUS_ACTIVE = "ACTIVE";

  public TenantInvoiceProviderConfig {
    if (id <= 0 || tenantId <= 0) {
      throw new IllegalArgumentException("id and tenantId must be positive");
    }
    if (providerCode == null || providerCode.isBlank()) {
      throw new IllegalArgumentException("providerCode is required");
    }
    if (authMode == null || (!AUTH_ISV_OAUTH.equalsIgnoreCase(authMode.trim())
        && !AUTH_TENANT_DIRECT.equalsIgnoreCase(authMode.trim()))) {
      throw new IllegalArgumentException("authMode must be ISV_OAUTH or TENANT_DIRECT");
    }
    if (salerTaxNum == null || salerTaxNum.isBlank()) {
      throw new IllegalArgumentException("salerTaxNum (userTax) is required");
    }
    if (credentialRef == null || credentialRef.isBlank()) {
      throw new IllegalArgumentException("credentialRef is required");
    }
    assertSecretRef(credentialRef, "credentialRef");
    if (tokenRef != null && !tokenRef.isBlank()) {
      assertSecretRef(tokenRef, "tokenRef");
    }
    if (callbackSecretRef != null && !callbackSecretRef.isBlank()) {
      assertSecretRef(callbackSecretRef, "callbackSecretRef");
    }
    if (status == null || status.isBlank() || effectiveFrom == null) {
      throw new IllegalArgumentException("status and effectiveFrom are required");
    }
    providerCode = providerCode.trim().toUpperCase(Locale.ROOT);
    authMode = authMode.trim().toUpperCase(Locale.ROOT);
    salerTaxNum = salerTaxNum.trim().toUpperCase(Locale.ROOT);
    salerName = salerName == null ? "" : salerName.trim();
    status = status.trim().toUpperCase(Locale.ROOT);
  }

  public boolean isTenantDirect() {
    return AUTH_TENANT_DIRECT.equals(authMode);
  }

  public boolean effectiveAt(Instant now) {
    return STATUS_ACTIVE.equals(status) && !now.isBefore(effectiveFrom)
        && (effectiveTo == null || now.isBefore(effectiveTo));
  }

  public void requireTenant(long trustedTenantId) {
    if (tenantId != trustedTenantId) {
      throw new IllegalStateException("INVOICE_PROVIDER_TENANT_MISMATCH");
    }
  }

  public String maskedTaxNum() {
    if (salerTaxNum.length() <= 6) {
      return "******";
    }
    return salerTaxNum.substring(0, 3) + "****" + salerTaxNum.substring(salerTaxNum.length() - 3);
  }

  private static void assertSecretRef(String ref, String fieldName) {
    String trimmed = ref.trim();
    if (trimmed.contains("BEGIN ") || trimmed.startsWith("sk_") || trimmed.startsWith("key-")
        || trimmed.startsWith("secret-")) {
      throw new IllegalArgumentException(fieldName + " must be a SecretManager reference, not plaintext secret");
    }
  }
}
