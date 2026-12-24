package com.company.alop.iam.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.iam.api.enums.RoleStatus;
import com.company.alop.iam.api.enums.SupportSessionStatus;
import com.company.alop.iam.domain.auth.MfaChallenge;
import com.company.alop.iam.domain.event.SupportSessionAuditEvent;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.MembershipId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.role.PlatformRole;
import com.company.alop.iam.domain.service.PlatformAccessDomainService;
import com.company.alop.iam.domain.session.UserSession;
import com.company.alop.iam.domain.specification.ActiveSupportSessionSpecification;
import com.company.alop.iam.domain.supportsession.SupportSession;
import com.company.alop.iam.domain.user.PlatformUser;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PlatformAccessAndSupportSessionDomainTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");
  private static final TenantId TENANT_A = TenantId.of(1001L);
  private static final TenantId TENANT_B = TenantId.of(2002L);

  @Test
  void platformSupportAccessRequiresActiveAuditedSupportSession() {
    PlatformAccessDomainService service = new PlatformAccessDomainService();
    PlatformUser admin = new PlatformUser(UserId.of(99L), "ops-admin", "ACTIVE");
    PlatformRole role = new PlatformRole(
        1L, "PLATFORM_SUPPORT", "Support", RoleStatus.ACTIVE, Set.of("platform:support:read"));
    SupportSession session = new SupportSession(
        "ss-1", admin.userId(), TENANT_A, "Investigate ticket #42", "READ_ONLY",
        SupportSessionStatus.ACTIVE, NOW.minusSeconds(60), NOW.plusSeconds(600), null);

    SupportSessionAuditEvent event = service.authorizeSupportAccess(
        admin, List.of(role), "platform:support:read", session, TENANT_A, "READ_ONLY", NOW);
    assertEquals("SUPPORT_ACCESS_AUTHORIZED", event.action());
    assertEquals(TENANT_A.value(), event.tenantId());

    IamDomainException missingSession = assertThrows(
        IamDomainException.class,
        () -> service.authorizeSupportAccess(
            admin, List.of(role), "platform:support:read", null, TENANT_A, "READ_ONLY", NOW));
    assertEquals(IamErrorCodes.SUPPORT_SESSION_REQUIRED, missingSession.errorCode());

    IamDomainException wrongTenant = assertThrows(
        IamDomainException.class,
        () -> service.authorizeSupportAccess(
            admin, List.of(role), "platform:support:read", session, TENANT_B, "READ_ONLY", NOW));
    assertEquals(IamErrorCodes.CROSS_TENANT_ACCESS_DENIED, wrongTenant.errorCode());

    IamDomainException wrongScope = assertThrows(
        IamDomainException.class,
        () -> service.authorizeSupportAccess(
            admin, List.of(role), "platform:support:read", session, TENANT_A, "WRITE", NOW));
    assertEquals(IamErrorCodes.SUPPORT_SESSION_SCOPE_DENIED, wrongScope.errorCode());
  }

  @Test
  void supportSessionEnforcesExpiryAndRevocation() {
    SupportSession session = new SupportSession(
        "ss-2", UserId.of(99L), TENANT_A, "Audit", "FULL",
        SupportSessionStatus.ACTIVE, NOW.minusSeconds(60), NOW.plusSeconds(300), null);
    ActiveSupportSessionSpecification spec = new ActiveSupportSessionSpecification(TENANT_A, "WRITE", NOW);
    assertTrue(spec.isSatisfiedBy(session));

    IamDomainException expired = assertThrows(
        IamDomainException.class,
        () -> session.requireUsableFor(TENANT_A, "READ_ONLY", NOW.plusSeconds(300)));
    assertEquals(IamErrorCodes.SUPPORT_SESSION_EXPIRED, expired.errorCode());

    session.revoke(NOW);
    assertFalse(session.isActiveAt(NOW));
    IamDomainException revoked = assertThrows(
        IamDomainException.class,
        () -> session.requireUsableFor(TENANT_A, "READ_ONLY", NOW));
    assertEquals(IamErrorCodes.SUPPORT_SESSION_REVOKED, revoked.errorCode());
  }

  @Test
  void mfaChallengeAndUserSessionEnforceSingleUseAndExpiry() {
    MfaChallenge challenge = new MfaChallenge("ch-1", UserId.of(10L), NOW.plusSeconds(120), false);
    challenge.consume(NOW);
    assertTrue(challenge.isConsumed());

    IamDomainException doubleUse = assertThrows(IamDomainException.class, () -> challenge.consume(NOW));
    assertEquals(IamErrorCodes.CHALLENGE_ALREADY_CONSUMED, doubleUse.errorCode());

    MfaChallenge expired = new MfaChallenge("ch-2", UserId.of(10L), NOW.minusSeconds(1), false);
    IamDomainException expiredEx = assertThrows(IamDomainException.class, () -> expired.consume(NOW));
    assertEquals(IamErrorCodes.CHALLENGE_EXPIRED, expiredEx.errorCode());

    UserSession userSession = new UserSession(
        "sess-1", UserId.of(10L), TENANT_A, MembershipId.of(1L), NOW, NOW.plusSeconds(3600), null);
    assertTrue(userSession.isActiveAt(NOW.plusSeconds(10)));
    userSession.revoke(NOW.plusSeconds(20));
    assertFalse(userSession.isActiveAt(NOW.plusSeconds(25)));
  }
}
