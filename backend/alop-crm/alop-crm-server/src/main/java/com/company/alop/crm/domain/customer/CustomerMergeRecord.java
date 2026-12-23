package com.company.alop.crm.domain.customer;

import java.time.Instant;

/** Immutable record of a customer merge with snapshot JSON. */
public record CustomerMergeRecord(
    long id,
    long tenantId,
    long sourceCustomerId,
    long targetCustomerId,
    String mergeSnapshot,
    long mergedBy,
    Instant mergedAt) {}
