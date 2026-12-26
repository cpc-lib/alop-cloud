package cc.ivera.alop.agreement.api.dto;

import cc.ivera.alop.agreement.api.enums.ResourceTransferStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** Published view of a resource transfer (change room) request. */
public record ResourceTransferDto(
    long id,
    long tenantId,
    String transferNo,
    long agreementId,
    long customerId,
    long fromResourceUnitId,
    long toResourceUnitId,
    Instant requestedEffectiveAt,
    Instant actualEffectiveAt,
    String reasonType,
    String reason,
    BigDecimal priceDifference,
    BigDecimal depositDifference,
    String billingImpactStatus,
    ResourceTransferStatus status,
    String workflowInstanceId,
    int version) {}
