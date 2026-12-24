package com.company.alop.organization.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring table {@code resource_acl}.
 */
public record ResourceAclEntity(
    long id,
    long tenantId,
    String principalType,
    long principalId,
    String resourceType,
    long resourceId,
    String permissionCode,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo) {
}
