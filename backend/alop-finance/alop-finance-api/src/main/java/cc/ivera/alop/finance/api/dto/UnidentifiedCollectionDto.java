package cc.ivera.alop.finance.api.dto;

import cc.ivera.alop.finance.api.enums.UnidentifiedCollectionStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record UnidentifiedCollectionDto(
    long id,
    long tenantId,
    String sourceType,
    long sourceId,
    String payerNameRaw,
    String currency,
    BigDecimal amount,
    Instant receivedAt,
    UnidentifiedCollectionStatus status,
    Long claimedCustomerId,
    Long claimedAgreementId,
    Long resultingCollectionId,
    int version) {}
