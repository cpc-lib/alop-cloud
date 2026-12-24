package com.company.alop.asset.infrastructure.persistence.entity;

import java.time.Instant;

public record ListingEntity(
    long id,
    long tenantId,
    String listingNo,
    long resourceUnitId,
    long offeringId,
    String channel,
    String title,
    String status,
    Instant publishedAt,
    Instant unpublishedAt,
    int version) {
}
