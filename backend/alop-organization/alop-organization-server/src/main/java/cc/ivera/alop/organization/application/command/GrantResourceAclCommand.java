package cc.ivera.alop.organization.application.command;

import cc.ivera.alop.organization.api.enums.PrincipalType;
import java.time.Instant;

/**
 * Command to grant a tenant-scoped explicit {@code resource_acl} entry.
 */
public record GrantResourceAclCommand(
    long tenantId,
    PrincipalType principalType,
    long principalId,
    String resourceType,
    long resourceId,
    String permissionCode,
    Instant effectiveFrom,
    Instant effectiveTo) {
}
