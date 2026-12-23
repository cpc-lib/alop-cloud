package com.company.alop.asset.api.dto;

import java.math.BigDecimal;

public record CorrectMeterReadingRequest(
    BigDecimal previousReading, BigDecimal currentReading, String reason, Long evidenceFileId) {
}
