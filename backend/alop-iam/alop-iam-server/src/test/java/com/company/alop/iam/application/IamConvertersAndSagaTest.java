package com.company.alop.iam.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.iam.api.enums.DataScopeType;
import com.company.alop.iam.api.enums.RoleStatus;
import com.company.alop.iam.api.enums.SupportSessionStatus;
import com.company.alop.iam.application.assembler.IamViewAssembler;
import com.company.alop.iam.application.command.DisableMembershipCommand;
import com.company.alop.iam.application.query.ListTenantUsersQuery;
import com.company.alop.iam.application.saga.TenantProvisioningSagaState;
import com.company.alop.iam.application.service.IamSigningKeyRecord;
import com.company.alop.iam.application.service.SupportSessionStore;
import com.company.alop.iam.application.service.TenantRbacRepository;
import com.company.alop.iam.domain.event.MembershipDisabledEvent;
import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import com.company.alop.iam.domain.model.RoleId;
import com.company.alop.iam.domain.model.TenantId;
import com.company.alop.iam.domain.model.UserId;
import com.company.alop.iam.domain.permission.DataScopeGrant;
import com.company.alop.iam.domain.role.Role;
import com.company.alop.iam.domain.supportsession.SupportSession;
import com.company.alop.iam.infrastructure.mq.IamEventRoutingKeys;
import com.company.alop.iam.infrastructure.mq.IamOutboxEventPublisher;
import com.company.alop.iam.infrastructure.persistence.converter.IamSigningKeyConverter;
import com.company.alop.iam.infrastructure.persistence.converter.RoleRecordConverter;
import com.company.alop.iam.infrastructure.persistence.converter.SupportSessionConverter;
import com.company.alop.iam.infrastructure.persistence.entity.IamSigningKeyEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IamConvertersAndSagaTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void signingKeyConverterRoundTripsRecordAndEntity() {
    IamSigningKeyEntity entity = new IamSigningKeyEntity();
    entity.setKid("kid-1");
    entity.setAlgorithm("RS256");
    entity.setPublicKeyPem("PUB");
    entity.setPrivateKeyCiphertext("ENC");
    entity.setStatus("ACTIVE");
    entity.setCreatedAt(Timestamp.from(NOW));
    entity.setVersion(2);

    IamSigningKeyRecord record = IamSigningKeyConverter.toRecord(entity);
    IamSigningKeyEntity back = IamSigningKeyConverter.toEntity(record);
    assertEquals("kid-1", back.getKid());
    assertEquals("ACTIVE", back.getStatus());
    assertEquals(2, back.getVersion());
    assertEquals(NOW, back.getCreatedAt().toInstant());
  }

  @Test
  void supportSessionAndRoleConvertersPreserveFields() {
    SupportSessionStore.StoredSupportSession stored = new SupportSessionStore.StoredSupportSession(
        "ss-9", 1001L, 99L, "ACTIVE", "Ticket", "READ_ONLY", NOW.plusSeconds(600), NOW);
    SupportSession domain = SupportSessionConverter.toDomain(stored);
    assertEquals(SupportSessionStatus.ACTIVE, domain.status());
    assertEquals(stored, SupportSessionConverter.toStored(domain));

    TenantRbacRepository.RoleRecord roleRecord = new TenantRbacRepository.RoleRecord(
        5L, 1001L, "OPS", "Operations", "ACTIVE", 1);
    Role role = RoleRecordConverter.toDomain(roleRecord, DataScopeType.TEAM_ONLY, Set.of(1L), 3);
    assertEquals(RoleStatus.ACTIVE, role.status());
    assertEquals(roleRecord, RoleRecordConverter.toRecord(role));
    assertEquals(roleRecord, IamViewAssembler.toRoleRecord(role));

    var scopeView = IamViewAssembler.toDataScopeView(
        new DataScopeGrant(TenantId.of(1001L), UserId.of(10L), DataScopeType.ORG_ONLY, Set.of(20L), Set.of()));
    assertEquals("ORG_ONLY", scopeView.scopeType());
  }

  @Test
  void outboxPublisherBuildsEnvelopeAndSagaEnforcesStepOrder() {
    IamOutboxEventPublisher publisher = new IamOutboxEventPublisher();
    MembershipDisabledEvent event = new MembershipDisabledEvent(
        "evt-1", 1001L, 11L, 22L, "LEFT", "Resigned", NOW);
    IamOutboxEventPublisher.OutboxEnvelope env = publisher.toEnvelope(event);
    assertEquals(IamEventRoutingKeys.MEMBERSHIP_DISABLED, env.routingKey());
    assertEquals("LEFT", env.payload().get("targetStatus"));

    TenantProvisioningSagaState saga = new TenantProvisioningSagaState("req-1", 1001L);
    saga.advanceTo(TenantProvisioningSagaState.Step.USER_CREATED);
    saga.advanceTo(TenantProvisioningSagaState.Step.MEMBERSHIP_CREATED);
    saga.advanceTo(TenantProvisioningSagaState.Step.ROLE_ASSIGNED);
    saga.advanceTo(TenantProvisioningSagaState.Step.COMPLETED);

    IamDomainException invalid = assertThrows(
        IamDomainException.class, () -> saga.fail("LATE_ERROR"));
    assertEquals(IamErrorCodes.SAGA_INVALID_TRANSITION, invalid.errorCode());
  }

  @Test
  void commandAndQueryRecordsValidateBounds() {
    ListTenantUsersQuery query = new ListTenantUsersQuery(1001L, "alice", "ACTIVE", 0, 500);
    assertEquals(1, query.pageNo());
    assertEquals(200, query.pageSize());
    assertEquals(0, query.offset());

    assertThrows(
        IllegalArgumentException.class, () -> new DisableMembershipCommand(1001L, 1L, " ", 0));
  }
}
