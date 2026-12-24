package com.company.alop.organization.application.query;

import java.time.Instant;

/**
 * Query to fetch effective-dated ownership history for a business object.
 */
public record GetOwnershipHistoryQuery(
    long tenantId,
    String businessType,
    long businessId,
    Instant effectiveAt) {
}
