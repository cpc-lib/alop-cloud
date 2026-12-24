package com.company.alop.organization.api.dto;

import java.time.Instant;

/**
 * Projection of a tenant-scoped explicit {@code resource_acl} grant.
 */
public record ResourceAclDto(
    long id,
    long tenantId,
    String principalType,
    long principalId,
    String resourceType,
    long resourceId,
    String permissionCode,
    Instant effectiveFrom,
    Instant effectiveTo) {
}
