package cc.ivera.alop.finance.api.dto;

import cc.ivera.alop.finance.api.enums.CollectionStatus;
import java.math.BigDecimal;

public record CollectionDto(
    long id,
    long tenantId,
    String collectionNo,
    long customerId,
    String sourceType,
    long sourceId,
    String currency,
    BigDecimal amount,
    BigDecimal allocatedAmount,
    BigDecimal unallocatedAmount,
    CollectionStatus status,
    int version) {}
