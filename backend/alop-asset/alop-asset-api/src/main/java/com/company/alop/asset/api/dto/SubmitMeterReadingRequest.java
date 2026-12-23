package com.company.alop.asset.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record SubmitMeterReadingRequest(
    Instant periodStart, Instant periodEnd, BigDecimal previousReading,
    BigDecimal currentReading, String sourceType, Long evidenceFileId, Long handoverOrderId) {
}
