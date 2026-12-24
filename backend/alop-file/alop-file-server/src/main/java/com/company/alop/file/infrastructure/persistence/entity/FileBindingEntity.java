package com.company.alop.file.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mapping to {@code file_binding}. */
public record FileBindingEntity(
    long id,
    long tenantId,
    long fileId,
    String businessType,
    long businessId,
    String tag,
    long boundBy,
    LocalDateTime createdAt) {}
