package com.company.alop.infra.api.dto;

import com.company.alop.infra.api.enums.ConfigValueType;
import java.time.Instant;

/** Read model for a versioned tenant configuration entry. */
public record ConfigEntryDto(
        long id,
        long tenantId,
        String configKey,
        String configValue,
        ConfigValueType valueType,
        String status,
        int version,
        Instant updatedAt) {
}
