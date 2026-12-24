package com.company.alop.payment.application.service;

import java.util.Map;
import java.util.Optional;

/**
 * Resolves per-tenant direct-merchant callback verification material (HMAC secret or RSA2 public key)
 * strictly by the bound merchant's {@code credentialRef} (never plaintext secrets in DB).
 *
 * <p>Implementations MUST fail closed (return {@link Optional#empty()}) when a {@code credentialRef}
 * is missing or unknown, and MUST NEVER fall back to another tenant's key or a platform key.
 */
@FunctionalInterface
public interface TenantMerchantCallbackKeyResolver {

  /**
   * @param credentialRef secret-manager reference stored on {@code tenant_payment_merchant.credential_ref}
   * @return resolved HMAC secret or PEM/Base64 RSA2 public key, or empty if unconfigured
   */
  Optional<String> resolveCallbackKey(String credentialRef);

  static TenantMerchantCallbackKeyResolver noop() {
    return ref -> Optional.empty();
  }

  static TenantMerchantCallbackKeyResolver fromMap(Map<String, String> keysByCredentialRef) {
    Map<String, String> copy = keysByCredentialRef == null ? Map.of() : Map.copyOf(keysByCredentialRef);
    return ref -> {
      if (ref == null || ref.isBlank()) {
        return Optional.empty();
      }
      String val = copy.get(ref.trim());
      return (val == null || val.isBlank()) ? Optional.empty() : Optional.of(val.trim());
    };
  }
}
