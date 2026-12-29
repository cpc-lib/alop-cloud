package cc.ivera.alop.organization.application.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.organization.api.enums.OrganizationUnitType;
import cc.ivera.alop.organization.api.enums.OwnershipBusinessType;
import cc.ivera.alop.organization.api.enums.PrincipalType;
import cc.ivera.alop.organization.api.enums.ResourceRelationType;
import cc.ivera.alop.organization.application.query.GetOwnershipHistoryQuery;
import cc.ivera.alop.organization.application.query.OrganizationQueryHandler;
import cc.ivera.alop.organization.application.saga.MembershipOffboardingTransferSaga;
import cc.ivera.alop.organization.domain.acl.ResourceAclGrant;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeam;
import cc.ivera.alop.organization.domain.managementteam.ManagementTeamMember;
import cc.ivera.alop.organization.domain.model.OrganizationDomainException;
import cc.ivera.alop.organization.domain.organizationunit.OrganizationUnit;
import cc.ivera.alop.organization.domain.policy.DataScopeType;
import cc.ivera.alop.organization.domain.repository.ManagementTeamRepository;
import cc.ivera.alop.organization.domain.repository.OrganizationUnitRepository;
import cc.ivera.alop.organization.domain.repository.ResourceResponsibilityRepository;
import cc.ivera.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import cc.ivera.alop.organization.domain.resourceresponsibility.TeamResourceRelation;
import cc.ivera.alop.organization.infrastructure.integration.InMemoryOrganizationEventPublisher;
import cc.ivera.alop.organization.infrastructure.integration.OrganizationOutboxAdapter;
import cc.ivera.alop.organization.infrastructure.mq.OrganizationEventMessage;
import cc.ivera.alop.organization.infrastructure.mq.OrganizationEventRoutingKeys;
import cc.ivera.alop.organization.infrastructure.mq.OrganizationMqProducer;
import cc.ivera.alop.organization.interfaces.internal.OrganizationInternalFacade;
import cc.ivera.alop.organization.interfaces.mq.OrganizationMembershipEventListener;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OrganizationCommandQuerySagaTest {

  private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

  @Test
  void executesCommandsQueriesSagaAndOutboxEventPipeline() throws Exception {
    InMemoryOrgRepo orgRepo = new InMemoryOrgRepo();
    InMemoryTeamRepo teamRepo = new InMemoryTeamRepo();
    InMemoryRespRepo respRepo = new InMemoryRespRepo();
    InMemoryOrganizationEventPublisher eventPublisher = new InMemoryOrganizationEventPublisher();
    AtomicLong eventSeq = new AtomicLong(1);
    OrganizationOutboxAdapter outbox = new OrganizationOutboxAdapter(
        eventPublisher, () -> "evt-" + eventSeq.getAndIncrement());
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    OrganizationCommandHandler commands = new OrganizationCommandHandler(
        orgRepo, teamRepo, respRepo, new AtomicLong(100)::incrementAndGet, clock, outbox::forward);
    OrganizationQueryHandler queries = new OrganizationQueryHandler(orgRepo, teamRepo, respRepo, clock);
    OrganizationInternalFacade internalFacade = new OrganizationInternalFacade(queries);

    var hq = commands.handle(new CreateOrganizationCommand(10L, null, "HQ", "HQ", OrganizationUnitType.COMPANY));
    var east = commands.handle(new CreateOrganizationCommand(10L, hq.id(), "EAST", "East", OrganizationUnitType.REGION));
    assertEquals(1, internalFacade.listOrganizationTree(10L).size());
    assertTrue(internalFacade.listOrganizationTree(20L).isEmpty());
    assertEquals(List.of(hq.id(), east.id()),
        internalFacade.resolveDataScope(10L, 1L, hq.id(), DataScopeType.ORG_AND_SUB, NOW).allowedOrgIds());

    var team = commands.handle(new CreateTeamCommand(10L, "OPS", "Ops Team"));
    commands.handle(new AddTeamMemberCommand(10L, team.id(), 50L, "LEAD", NOW.minusSeconds(60), NOW.plusSeconds(3600)));
    commands.handle(new AssignTeamResourceCommand(
        10L, team.id(), "ASSET", 900L, ResourceRelationType.PRIMARY, NOW.minusSeconds(60), null));
    commands.handle(new GrantResourceAclCommand(
        10L, PrincipalType.MEMBERSHIP, 51L, "ASSET", 901L, "asset:read", NOW.minusSeconds(60), null));

    assertEquals(List.of(team.id()),
        internalFacade.resolveDataScope(10L, 50L, null, DataScopeType.TEAM, NOW).allowedTeamIds());
    assertTrue(internalFacade.resolveDataScope(20L, 50L, null, DataScopeType.TEAM, NOW).allowedTeamIds().isEmpty());

    // Offboarding saga via MQ listener (durable idempotent replay & tenant isolation)
    JdbcDataSource sagaDs = new JdbcDataSource();
    sagaDs.setURL("jdbc:h2:mem:org_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (InputStream in = getClass().getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql");
         Connection conn = sagaDs.getConnection();
         Statement st = conn.createStatement()) {
      for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }
    AtomicLong sagaIds = new AtomicLong(5000L);
    JdbcSagaStore sagaStore = new JdbcSagaStore(sagaIds::incrementAndGet, clock);
    DurableSagaExecutor sagaExecutor =
        new DurableSagaExecutor(sagaStore, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), clock);
    MembershipOffboardingTransferSaga saga =
        new MembershipOffboardingTransferSaga(commands, sagaDs, sagaStore, sagaExecutor);
    OrganizationMembershipEventListener listener = new OrganizationMembershipEventListener(saga);

    var payload = new OrganizationMembershipEventListener.MembershipDisabledPayload(
        "msg-1",
        10L,
        50L,
        60L,
        List.of(new MembershipOffboardingTransferSaga.PendingOwnershipItem(OwnershipBusinessType.CUSTOMER, 700L)),
        1L,
        NOW);
    var first = listener.onMembershipDisabled(payload);
    assertEquals(MembershipOffboardingTransferSaga.SagaStatus.COMPLETED, first.status());
    assertEquals(1, first.transferredCount());
    assertFalse(first.replayed());

    var replay = listener.onMembershipDisabled(payload);
    assertTrue(replay.replayed());
    assertEquals(1, replay.transferredCount());

    assertThrows(OrganizationDomainException.class, () -> listener.onMembershipDisabled(
        new OrganizationMembershipEventListener.MembershipDisabledPayload(
            "msg-1", 20L, 50L, 60L, List.of(), 1L, NOW)));

    // Pending transfer task when replacement owner is missing
    var deferred = listener.onMembershipDisabled(
        new OrganizationMembershipEventListener.MembershipDisabledPayload(
            "msg-2", 10L, 51L, null,
            List.of(new MembershipOffboardingTransferSaga.PendingOwnershipItem(OwnershipBusinessType.ASSET, 701L)),
            1L, NOW));
    assertEquals(MembershipOffboardingTransferSaga.SagaStatus.PENDING_TRANSFER_TASK, deferred.status());

    // Query effective-dated ownership history
    var history = queries.handle(new GetOwnershipHistoryQuery(10L, "CUSTOMER", 700L, NOW));
    assertEquals(1, history.size());
    assertEquals(60L, history.get(0).newOwnerId());
    assertTrue(queries.handle(new GetOwnershipHistoryQuery(20L, "CUSTOMER", 700L, NOW)).isEmpty());

    // Forward published events through MQ producer
    List<OrganizationEventMessage> messages = new ArrayList<>();
    OrganizationMqProducer producer = new OrganizationMqProducer(messages::add);
    eventPublisher.publishedEvents().forEach(producer::publish);
    assertEquals(1, messages.size());
    assertEquals(OrganizationEventRoutingKeys.CUSTOMER_OWNER_CHANGED, messages.get(0).routingKey());
  }

  private static final class InMemoryOrgRepo implements OrganizationUnitRepository {
    private final Map<Long, OrganizationUnit> store = new HashMap<>();

    @Override public void save(OrganizationUnit unit) { store.put(unit.id(), unit); }
    @Override public Optional<OrganizationUnit> findById(long tenantId, long orgId) {
      return Optional.ofNullable(store.get(orgId)).filter(u -> u.tenantId() == tenantId);
    }
    @Override public List<OrganizationUnit> listByTenant(long tenantId) {
      return store.values().stream().filter(u -> u.tenantId() == tenantId).toList();
    }
    @Override public List<Long> findSubtreeIds(long tenantId, long orgId) {
      return findById(tenantId, orgId)
          .map(root -> store.values().stream()
              .filter(u -> u.tenantId() == tenantId && u.isActive()
                  && (u.id() == orgId || u.isDescendantOf(root.path())))
              .map(OrganizationUnit::id).sorted().toList())
          .orElse(List.of());
    }
  }

  private static final class InMemoryTeamRepo implements ManagementTeamRepository {
    private final Map<Long, ManagementTeam> teams = new HashMap<>();
    private final List<ManagementTeamMember> members = new ArrayList<>();

    @Override public void save(ManagementTeam team) { teams.put(team.id(), team); }
    @Override public Optional<ManagementTeam> findById(long tenantId, long teamId) {
      return Optional.ofNullable(teams.get(teamId)).filter(t -> t.tenantId() == tenantId);
    }
    @Override public List<ManagementTeam> listByTenant(long tenantId) {
      return teams.values().stream().filter(t -> t.tenantId() == tenantId).toList();
    }
    @Override public void saveMember(ManagementTeamMember member) { members.add(member); }
    @Override public List<Long> findActiveTeamIdsForMembership(long tenantId, long membershipId, Instant now) {
      return members.stream()
          .filter(m -> m.tenantId() == tenantId && m.membershipId() == membershipId && m.isActiveAt(now))
          .map(ManagementTeamMember::teamId).distinct().sorted().toList();
    }
  }

  private static final class InMemoryRespRepo implements ResourceResponsibilityRepository {
    private final List<TeamResourceRelation> relations = new ArrayList<>();
    private final List<ResourceAclGrant> acls = new ArrayList<>();
    private final List<OwnershipHistory> histories = new ArrayList<>();

    @Override public void saveTeamResourceRelation(TeamResourceRelation relation) { relations.add(relation); }
    @Override public boolean hasTeamResourceAccess(
        long tenantId, long membershipId, String resourceType, long resourceId, Instant now) {
      return relations.stream().anyMatch(r -> r.covers(tenantId, resourceType, resourceId, now));
    }
    @Override public void saveResourceAcl(ResourceAclGrant grant) { acls.add(grant); }
    @Override public boolean hasResourceAclGrant(
        long tenantId, long membershipId, String resourceType, long resourceId, String permissionCode, Instant now) {
      return acls.stream().anyMatch(a -> a.grants(tenantId, membershipId, null, resourceType, resourceId, permissionCode, now));
    }
    @Override public void saveOwnershipHistory(OwnershipHistory history) { histories.add(history); }
    @Override public List<OwnershipHistory> listOwnershipHistory(long tenantId, String businessType, long businessId) {
      return histories.stream()
          .filter(h -> h.tenantId() == tenantId
              && h.businessType().name().equalsIgnoreCase(businessType)
              && h.businessId() == businessId)
          .toList();
    }
  }
}
