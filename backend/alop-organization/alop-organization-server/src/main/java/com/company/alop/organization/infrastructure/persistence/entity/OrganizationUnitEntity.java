package com.company.alop.organization.infrastructure.persistence.entity;

/**
 * Persistence entity mirroring table {@code organization_unit}.
 */
public record OrganizationUnitEntity(
    long id,
    long tenantId,
    Long parentId,
    String orgCode,
    String orgName,
    String orgType,
    String path,
    int levelNo,
    String status) {
}
