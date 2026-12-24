package com.company.alop.organization.api.dto;

/**
 * Flat representation of an organization unit within a tenant.
 */
public record OrganizationUnitDto(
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
