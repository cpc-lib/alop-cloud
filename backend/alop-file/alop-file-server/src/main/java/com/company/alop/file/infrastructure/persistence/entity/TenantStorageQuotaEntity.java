package com.company.alop.file.infrastructure.persistence.entity;

/** Persistence entity mapping to {@code tenant_storage_quota}. */
public record TenantStorageQuotaEntity(
    long tenantId,
    long maxStorageBytes,
    long usedStorageBytes,
    int version) {}
