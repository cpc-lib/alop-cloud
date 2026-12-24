package com.company.alop.billing.infrastructure.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/**
 * Port for reading verified meter readings from Utility/Asset services.
 * Billing never queries another bounded context's database directly.
 */
public interface MeterReadingClient {

  record MeterReadingSnapshot(
      long tenantId,
      long meterId,
      long readingId,
      BigDecimal readingValue,
      BigDecimal multiplier,
      boolean verified,
      Instant readAt) {}

  Optional<MeterReadingSnapshot> findVerifiedReading(long tenantId, long meterId, long readingId);
}
