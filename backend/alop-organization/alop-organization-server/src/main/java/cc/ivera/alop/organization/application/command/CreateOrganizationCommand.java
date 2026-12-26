package cc.ivera.alop.organization.application.command;

import cc.ivera.alop.organization.api.enums.OrganizationUnitType;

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
