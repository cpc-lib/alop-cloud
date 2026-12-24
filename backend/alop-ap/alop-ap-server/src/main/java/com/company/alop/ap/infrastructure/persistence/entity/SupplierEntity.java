package com.company.alop.ap.infrastructure.persistence.entity;

import java.time.Instant;

/** Flat persistence entity matching the AP {@code supplier} table. */
public record SupplierEntity(
    long id,
    long tenantId,
    String supplierNo,
    String supplierName,
    String supplierType,
    String taxNo,
    String bankName,
    String bankAccountCiphertext,
    String bankAccountHash,
    String status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
