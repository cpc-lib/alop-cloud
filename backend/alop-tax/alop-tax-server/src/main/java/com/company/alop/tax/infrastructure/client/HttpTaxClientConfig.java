package com.company.alop.tax.infrastructure.client;

import java.time.Duration;
import java.util.Objects;

/**
 * Validated configuration value object for downstream HTTP tax clients.
 */
public record HttpTaxClientConfig(
    String baseUrl,
    Duration connectTimeout,
    Duration readTimeout,
    String internalAuthHeaderName) {

  public HttpTaxClientConfig {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("baseUrl must not be blank");
    }
    baseUrl = baseUrl.trim();
    Objects.requireNonNull(connectTimeout, "connectTimeout must not be null");
    Objects.requireNonNull(readTimeout, "readTimeout must not be null");
    if (connectTimeout.isZero() || connectTimeout.isNegative()
        || readTimeout.isZero() || readTimeout.isNegative()) {
      throw new IllegalArgumentException("timeouts must be positive");
    }
    if (internalAuthHeaderName == null || internalAuthHeaderName.isBlank()) {
      internalAuthHeaderName = "X-Internal-Auth-Token";
    }
  }
}
