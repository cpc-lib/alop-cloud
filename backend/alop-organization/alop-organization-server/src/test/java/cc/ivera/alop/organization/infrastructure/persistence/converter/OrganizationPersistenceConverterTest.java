package cc.ivera.alop.organization.infrastructure.persistence.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.organization.api.enums.OrganizationUnitType;
import cc.ivera.alop.organization.api.enums.OwnershipBusinessType;
import cc.ivera.alop.organization.api.enums.PrincipalType;
import cc.ivera.alop.organization.api.enums.ResourceRelationType;
import cc.ivera.alop.organization.domain.acl.ResourceAclGrant;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeam;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeamMember;
import cc.ivera.alop.organization.domain.model.EffectiveWindow;
import cc.ivera.alop.organization.domain.organizationunit.OrganizationUnit;
import cc.ivera.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import cc.ivera.alop.organization.domain.resourceresponsibility.TeamResourceRelation;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class OrganizationPersistenceConverterTest {

  private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");
  private static final Instant T1 = Instant.parse("2026-12-31T23:59:59Z");

  @Test
  void roundTripsAllDomainModelsThroughPersistenceEntities() {
    OrganizationUnit unit = OrganizationUnit.createRoot(1L, 10L, "HQ", "Headquarters", OrganizationUnitType.COMPANY);
    var unitRoundTrip = OrganizationPersistenceConverter.toDomain(OrganizationPersistenceConverter.toEntity(unit));
    assertEquals(unit.id(), unitRoundTrip.id());
    assertEquals(unit.path(), unitRoundTrip.path());
    assertEquals(unit.orgType(), unitRoundTrip.orgType());

    ManagementTeam team = ManagementTeam.create(2L, 10L, "T1", "Team 1");
    var teamRoundTrip = OrganizationPersistenceConverter.toDomain(OrganizationPersistenceConverter.toEntity(team));
    assertEquals(team.teamCode(), teamRoundTrip.teamCode());
    assertEquals(team.version(), teamRoundTrip.version());

    ManagementTeamMember member = new ManagementTeamMember(
        3L, 10L, 2L, 50L, "LEAD", EffectiveWindow.between(T0, T1), "ACTIVE");
    var memberRoundTrip = OrganizationPersistenceConverter.toDomain(OrganizationPersistenceConverter.toEntity(member));
    assertEquals(member.effectiveWindow(), memberRoundTrip.effectiveWindow());

    TeamResourceRelation relation = new TeamResourceRelation(
        4L, 10L, 2L, "ASSET", 900L, ResourceRelationType.PRIMARY, EffectiveWindow.between(T0, T1));
    var relationRoundTrip = OrganizationPersistenceConverter.toDomain(
        OrganizationPersistenceConverter.toEntity(relation));
    assertEquals(relation.resourceType(), relationRoundTrip.resourceType());
    assertEquals(relation.effectiveWindow(), relationRoundTrip.effectiveWindow());

    ResourceAclGrant grant = new ResourceAclGrant(
        5L, 10L, PrincipalType.TEAM, 2L, "ASSET", 900L, "asset:read", EffectiveWindow.between(T0, null));
    var grantRoundTrip = OrganizationPersistenceConverter.toDomain(OrganizationPersistenceConverter.toEntity(grant));
    assertEquals(grant.permissionCode(), grantRoundTrip.permissionCode());
    assertEquals(grant.effectiveWindow(), grantRoundTrip.effectiveWindow());

    OwnershipHistory history = OwnershipHistory.recordTransfer(
        6L, 10L, OwnershipBusinessType.CUSTOMER, 700L, 50L, 60L, "transfer", 1L, T0, T0, T1);
    var historyRoundTrip = OrganizationPersistenceConverter.toDomain(
        OrganizationPersistenceConverter.toEntity(history));
    assertEquals(history.businessType(), historyRoundTrip.businessType());
    assertEquals(history.effectiveWindow(), historyRoundTrip.effectiveWindow());
  }
}
