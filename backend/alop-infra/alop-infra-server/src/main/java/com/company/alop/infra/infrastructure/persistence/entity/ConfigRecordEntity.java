package com.company.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for {@code system_config}. */
public record ConfigRecordEntity(
        long id,
        long tenantId,
        String configKey,
        String configValue,
        String valueType,
        String status,
        int version,
        LocalDateTime updatedAt) {
}
