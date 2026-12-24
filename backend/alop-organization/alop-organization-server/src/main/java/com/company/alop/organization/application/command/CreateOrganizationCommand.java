package com.company.alop.organization.application.command;

import com.company.alop.organization.api.enums.OrganizationUnitType;

/**
 * Command matching V7.0 SPEC {@code CreateOrganization}.
 */
public record CreateOrganizationCommand(
    long tenantId,
    Long parentId,
    String orgCode,
    String orgName,
    OrganizationUnitType orgType) {
}
