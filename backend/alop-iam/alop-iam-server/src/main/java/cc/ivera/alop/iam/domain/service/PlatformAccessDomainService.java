package cc.ivera.alop.iam.domain.service;

import cc.ivera.alop.iam.domain.event.SupportSessionAuditEvent;
import cc.ivera.alop.iam.domain.model.TenantId;
import cc.ivera.alop.iam.domain.policy.PlatformAuthorizationPolicy;
import cc.ivera.alop.iam.domain.role.PlatformRole;
import cc.ivera.alop.iam.domain.supportsession.SupportSession;
import cc.ivera.alop.iam.domain.user.PlatformUser;
import java.time.Instant;
import java.util.Collection;
import java.util.Objects;
import java.util.UUID;

/** Pure domain service enforcing platform authorization and support-session access auditing. */
public final class PlatformAccessDomainService {

  public SupportSessionAuditEvent authorizeSupportAccess(
      PlatformUser operator,
      Collection<PlatformRole> platformRoles,
      String requiredPermission,
      SupportSession supportSession,
      TenantId targetTenantId,
      String requiredScope,
      Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    PlatformAuthorizationPolicy.requireTenantSupportAccess(
        operator, platformRoles, requiredPermission, supportSession, targetTenantId, requiredScope, now);
    return new SupportSessionAuditEvent(
        UUID.randomUUID().toString(),
        targetTenantId.value(),
        operator.userId().value(),
        supportSession.sessionId(),
        "SUPPORT_ACCESS_AUTHORIZED",
        supportSession.reason(),
        now);
  }
}
