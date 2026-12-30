package cc.ivera.alop.organization.application.command;

import cc.ivera.alop.organization.api.dto.ManagementTeamDto;
import cc.ivera.alop.organization.api.dto.OrganizationUnitDto;
import cc.ivera.alop.organization.api.dto.OwnershipHistoryDto;
import cc.ivera.alop.organization.api.dto.ResourceAclDto;
import cc.ivera.alop.organization.application.assembler.OrganizationDtoAssembler;
import cc.ivera.alop.organization.domain.acl.ResourceAclGrant;
import cc.ivera.alop.organization.domain.event.DomainEvent;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeam;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeamMember;
import cc.ivera.alop.organization.domain.model.EffectiveWindow;
import cc.ivera.alop.organization.domain.model.OrganizationDomainException;
import cc.ivera.alop.organization.domain.model.OrganizationErrorCode;
import cc.ivera.alop.organization.domain.organizationunit.OrganizationUnit;
import cc.ivera.alop.organization.domain.repository.ManagementTeamRepository;
import cc.ivera.alop.organization.domain.repository.OrganizationUnitRepository;
import cc.ivera.alop.organization.domain.repository.ResourceResponsibilityRepository;
import cc.ivera.alop.organization.domain.resourceresponsibility.TeamResourceRelation;
import cc.ivera.alop.organization.domain.service.OrganizationHierarchyDomainService;
import cc.ivera.alop.organization.domain.service.OwnershipTransferDomainService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Application command handler orchestrating organization units, management teams,
 * resource responsibilities, ACL grants, and ownership transfers using domain services and ports.
 */
public class OrganizationCommandHandler {

  private final OrganizationUnitRepository orgRepository;
  private final ManagementTeamRepository teamRepository;
  private final ResourceResponsibilityRepository responsibilityRepository;
  private final OrganizationHierarchyDomainService hierarchyService;
  private final OwnershipTransferDomainService ownershipService;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final Consumer<DomainEvent> eventSink;
  private final ConcurrentHashMap<Long, Object> tenantTreeMonitors = new ConcurrentHashMap<>();

  public OrganizationCommandHandler(
      OrganizationUnitRepository orgRepository,
      ManagementTeamRepository teamRepository,
      ResourceResponsibilityRepository responsibilityRepository,
      LongSupplier idGenerator,
      Clock clock,
      Consumer<DomainEvent> eventSink) {
    this.orgRepository = Objects.requireNonNull(orgRepository, "orgRepository must not be null");
    this.teamRepository = Objects.requireNonNull(teamRepository, "teamRepository must not be null");
    this.responsibilityRepository = Objects.requireNonNull(
        responsibilityRepository, "responsibilityRepository must not be null");
    this.hierarchyService = new OrganizationHierarchyDomainService();
    this.ownershipService = new OwnershipTransferDomainService();
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.eventSink = eventSink == null ? ignored -> { } : eventSink;
  }

  public OrganizationUnitDto handle(CreateOrganizationCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    synchronized (tenantTreeMonitors.computeIfAbsent(cmd.tenantId(), ignored -> new Object())) {
      OrganizationUnit parent = null;
      if (cmd.parentId() != null) {
        parent = orgRepository.findById(cmd.tenantId(), cmd.parentId())
            .orElseThrow(() -> new OrganizationDomainException(OrganizationErrorCode.ORG_PARENT_NOT_FOUND));
      }
      OrganizationUnit created = hierarchyService.createUnit(
          idGenerator.getAsLong(), cmd.tenantId(), parent, cmd.orgCode(), cmd.orgName(), cmd.orgType());
      orgRepository.save(created);
      return OrganizationDtoAssembler.toDto(created);
    }
  }

  public OrganizationUnitDto handle(MoveOrganizationCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    synchronized (tenantTreeMonitors.computeIfAbsent(cmd.tenantId(), ignored -> new Object())) {
      OrganizationUnit unit = orgRepository.findById(cmd.tenantId(), cmd.orgUnitId())
          .orElseThrow(() -> new OrganizationDomainException(OrganizationErrorCode.ORG_NOT_FOUND));
      OrganizationUnit newParent = null;
      if (cmd.newParentId() != null) {
        newParent = orgRepository.findById(cmd.tenantId(), cmd.newParentId())
            .orElseThrow(() -> new OrganizationDomainException(OrganizationErrorCode.ORG_PARENT_NOT_FOUND));
      }
      List<OrganizationUnit> tenantUnits = orgRepository.listByTenant(cmd.tenantId());
      OrganizationHierarchyDomainService.MoveResult result =
          hierarchyService.moveUnit(unit, newParent, tenantUnits, clock.instant());
      orgRepository.save(result.movedUnit());
      for (OrganizationUnit rebased : result.rebasedDescendants()) {
        orgRepository.save(rebased);
      }
      eventSink.accept(result.event());
      return OrganizationDtoAssembler.toDto(result.movedUnit());
    }
  }

  public ManagementTeamDto handle(CreateTeamCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    ManagementTeam team = ManagementTeam.create(
        idGenerator.getAsLong(), cmd.tenantId(), cmd.teamCode(), cmd.teamName());
    teamRepository.save(team);
    return OrganizationDtoAssembler.toDto(team);
  }

  public long handle(AddTeamMemberCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    ManagementTeam team = teamRepository.findById(cmd.tenantId(), cmd.teamId())
        .orElseThrow(() -> new OrganizationDomainException(OrganizationErrorCode.TEAM_NOT_FOUND));
    Instant start = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : clock.instant();
    ManagementTeamMember member = new ManagementTeamMember(
        idGenerator.getAsLong(),
        cmd.tenantId(),
        cmd.teamId(),
        cmd.membershipId(),
        cmd.roleCode(),
        EffectiveWindow.between(start, cmd.effectiveTo()),
        ManagementTeamMember.STATUS_ACTIVE);
    team.addMember(member);
    teamRepository.saveMember(member);
    teamRepository.save(team);
    return member.id();
  }

  public long handle(AssignTeamResourceCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    teamRepository.findById(cmd.tenantId(), cmd.teamId())
        .orElseThrow(() -> new OrganizationDomainException(OrganizationErrorCode.TEAM_NOT_FOUND));
    Instant start = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : clock.instant();
    TeamResourceRelation relation = new TeamResourceRelation(
        idGenerator.getAsLong(),
        cmd.tenantId(),
        cmd.teamId(),
        cmd.resourceType(),
        cmd.resourceId(),
        cmd.relationType(),
        EffectiveWindow.between(start, cmd.effectiveTo()));
    responsibilityRepository.saveTeamResourceRelation(relation);
    return relation.id();
  }

  public ResourceAclDto handle(GrantResourceAclCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    Instant start = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : clock.instant();
    ResourceAclGrant grant = new ResourceAclGrant(
        idGenerator.getAsLong(),
        cmd.tenantId(),
        cmd.principalType(),
        cmd.principalId(),
        cmd.resourceType(),
        cmd.resourceId(),
        cmd.permissionCode(),
        EffectiveWindow.between(start, cmd.effectiveTo()));
    responsibilityRepository.saveResourceAcl(grant);
    return OrganizationDtoAssembler.toDto(grant);
  }

  public OwnershipHistoryDto handle(TransferOwnershipCommand cmd) {
    Objects.requireNonNull(cmd, "cmd must not be null");
    Instant now = clock.instant();
    OwnershipTransferDomainService.TransferResult result = ownershipService.transfer(
        idGenerator.getAsLong(),
        cmd.tenantId(),
        cmd.businessType(),
        cmd.businessId(),
        cmd.oldOwnerId(),
        cmd.newOwnerId(),
        cmd.reason(),
        cmd.changedBy(),
        now,
        cmd.effectiveFrom(),
        cmd.effectiveTo());
    responsibilityRepository.saveOwnershipHistory(result.history());
    eventSink.accept(result.event());
    return OrganizationDtoAssembler.toDto(result.history());
  }
}
