package com.company.alop.iam.application.assembler;

import com.company.alop.iam.application.service.SupportSessionStore;
import com.company.alop.iam.application.service.TenantRbacRepository;
import com.company.alop.iam.domain.permission.DataScopeGrant;
import com.company.alop.iam.domain.role.Role;
import com.company.alop.iam.domain.supportsession.SupportSession;
import com.company.alop.iam.interfaces.rest.PlatformSupportSessionController;
import java.util.List;
import java.util.Objects;

/** Assemblers converting IAM domain aggregates and value objects to API/application views. */
public final class IamViewAssembler {

  private IamViewAssembler() {
  }

  public record DataScopeView(
      long tenantId,
      long userId,
      String scopeType,
      List<Long> allowedOrgIds,
      List<Long> allowedTeamIds) {
  }

  public static TenantRbacRepository.RoleRecord toRoleRecord(Role role) {
    Objects.requireNonNull(role, "role must not be null");
    return new TenantRbacRepository.RoleRecord(
        role.roleId().value(),
        role.tenantId().value(),
        role.roleCode(),
        role.roleName(),
        role.status().name(),
        role.riskLevel());
  }

  public static PlatformSupportSessionController.SupportSessionView toSupportSessionView(
      SupportSession session) {
    Objects.requireNonNull(session, "session must not be null");
    return new PlatformSupportSessionController.SupportSessionView(
        session.sessionId(),
        session.targetTenantId().value(),
        session.staffUserId().value(),
        session.status().name(),
        session.reason(),
        session.scope(),
        session.expiresAt(),
        session.createdAt());
  }

  public static PlatformSupportSessionController.SupportSessionView toSupportSessionView(
      SupportSessionStore.StoredSupportSession stored) {
    Objects.requireNonNull(stored, "stored must not be null");
    return new PlatformSupportSessionController.SupportSessionView(
        stored.sessionId(),
        stored.tenantId(),
        stored.staffUserId(),
        stored.status(),
        stored.reason(),
        stored.scope(),
        stored.expiresAt(),
        stored.createdAt());
  }

  public static DataScopeView toDataScopeView(DataScopeGrant grant) {
    Objects.requireNonNull(grant, "grant must not be null");
    return new DataScopeView(
        grant.tenantId().value(),
        grant.userId().value(),
        grant.scopeType().name(),
        grant.allowedOrgIds().stream().sorted().toList(),
        grant.allowedTeamIds().stream().sorted().toList());
  }
}
