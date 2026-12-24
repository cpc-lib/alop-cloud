package com.company.alop.organization.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring table {@code team_resource_relation}.
 */
public record TeamResourceRelationEntity(
    long id,
    long tenantId,
    long teamId,
    String resourceType,
    long resourceId,
    String relationType,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo) {
}
