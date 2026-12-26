package cc.ivera.alop.organization.application.command;

/**
 * Command to reparent an organization unit within the same tenant.
 */
public record MoveOrganizationCommand(
    long tenantId,
    long orgUnitId,
    Long newParentId) {
}
