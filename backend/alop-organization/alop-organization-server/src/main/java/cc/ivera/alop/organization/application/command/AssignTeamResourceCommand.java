package cc.ivera.alop.organization.application.command;

import cc.ivera.alop.organization.api.enums.ResourceRelationType;
import java.time.Instant;

/**
 * Command to bind a business resource to a management team with an effective window.
 */
public record AssignTeamResourceCommand(
    long tenantId,
    long teamId,
    String resourceType,
    long resourceId,
    ResourceRelationType relationType,
    Instant effectiveFrom,
    Instant effectiveTo) {
}
