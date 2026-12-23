package com.company.alop.notification.domain.delivery;

import java.util.Objects;

public record ProviderResult(Type type, String providerMessageId, String detail) {

  public enum Type {
    ACCEPTED,
    REJECTED,
    UNKNOWN,
    TEMPORARY_FAILURE,
    FINAL_FAILURE
  }

  public ProviderResult {
    Objects.requireNonNull(type, "type must not be null");
  }

  public static ProviderResult accepted(String providerMessageId) {
    return new ProviderResult(Type.ACCEPTED, providerMessageId, null);
  }

  public static ProviderResult rejected(String detail) {
    return new ProviderResult(Type.REJECTED, null, detail);
  }

  public static ProviderResult unknown(String detail) {
    return new ProviderResult(Type.UNKNOWN, null, detail);
  }

  public static ProviderResult temporaryFailure(String detail) {
    return new ProviderResult(Type.TEMPORARY_FAILURE, null, detail);
  }

  public static ProviderResult finalFailure(String detail) {
    return new ProviderResult(Type.FINAL_FAILURE, null, detail);
  }
}
