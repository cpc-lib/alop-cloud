package com.company.alop.invoice.infrastructure.integration.nuonuo;

import java.util.Map;
import java.util.Optional;

/**
 * Secret-manager port resolving Nuonuo credentials ({@code credential_ref}, {@code token_ref},
 * {@code callback_secret_ref}) strictly per tenant configuration.
 * Implementations MUST fail closed and never fall back across tenants.
 */
@FunctionalInterface
public interface NuonuoCallbackKeyResolver {

  Optional<String> resolveSecret(String secretRef);

  static NuonuoCallbackKeyResolver noop() {
    return ref -> Optional.empty();
  }

  static NuonuoCallbackKeyResolver fromMap(Map<String, String> secretsByRef) {
    Map<String, String> copy = secretsByRef == null ? Map.of() : Map.copyOf(secretsByRef);
    return ref -> {
      if (ref == null || ref.isBlank()) {
        return Optional.empty();
      }
      String v = copy.get(ref.trim());
      return (v == null || v.isBlank()) ? Optional.empty() : Optional.of(v.trim());
    };
  }
}
