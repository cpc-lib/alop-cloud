package cc.ivera.alop.organization.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.organization.api.enums.OwnershipBusinessType;
import cc.ivera.alop.organization.application.command.OrganizationCommandHandler;
import cc.ivera.alop.organization.application.command.TransferOwnershipCommand;
import cc.ivera.alop.organization.domain.model.OrganizationDomainException;
import cc.ivera.alop.organization.domain.model.OrganizationErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating V7.0 SPEC closure for disabled memberships:
 * pending ownership is transferred durably via {@link DurableSagaExecutor} over
 * {@code saga_instance}/{@code saga_step}, or parked as {@code PENDING_TRANSFER_TASK} when no
 * replacement owner is available.
 */
public class MembershipOffboardingTransferSaga {

  public static final String SAGA_TYPE = "organization.membership_offboarding";
  public static final String STEP_TRANSFER_OWNERSHIP = "transfer_pending_ownership";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public enum SagaStatus {
    COMPLETED,
    PENDING_TRANSFER_TASK
  }

  public record PendingOwnershipItem(OwnershipBusinessType businessType, long businessId) {
    public PendingOwnershipItem {
      Objects.requireNonNull(businessType, "businessType must not be null");
      if (businessId <= 0) {
        throw new OrganizationDomainException(
            OrganizationErrorCode.OWNERSHIP_TRANSFER_INVALID, "businessId must be positive");
      }
    }
  }

  public record SagaResult(
      String idempotencyKey,
      long tenantId,
      long disabledMembershipId,
      SagaStatus status,
      int transferredCount,
      boolean replayed) {}

  public record OffboardingPayload(
      String idempotencyKey,
      long tenantId,
      long disabledMembershipId,
      Long replacementOwnerId,
      List<PendingOwnershipItem> pendingItems,
      long operatorMembershipId,
      String occurredAt,
      String outcomeStatus,
      int transferredCount) {

    OffboardingPayload withOutcome(String status, int count) {
      return new OffboardingPayload(
          idempotencyKey, tenantId, disabledMembershipId, replacementOwnerId, pendingItems,
          operatorMembershipId, occurredAt, status, count);
    }
  }

  private final OrganizationCommandHandler commandHandler;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;
  private final Map<String, Long> keyOwnerTenants = new ConcurrentHashMap<>();

  public MembershipOffboardingTransferSaga(
      OrganizationCommandHandler commandHandler,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public SagaResult execute(
      String idempotencyKey,
      long tenantId,
      long disabledMembershipId,
      Long replacementOwnerId,
      List<PendingOwnershipItem> pendingItems,
      long operatorMembershipId,
      Instant occurredAt) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT, "idempotencyKey must not be blank");
    }
    if (tenantId <= 0 || disabledMembershipId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "tenantId and disabledMembershipId must be positive");
    }
    Long owningTenant = keyOwnerTenants.get(idempotencyKey);
    if (owningTenant != null && owningTenant != tenantId) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN);
    }

    Optional<SagaInstance> existing = findSaga(tenantId, idempotencyKey);
    if (existing.isPresent() && existing.get().status().isTerminal()) {
      OffboardingPayload persisted = fromJson(existing.get().payloadJson(), OffboardingPayload.class);
      SagaStatus st = persisted.outcomeStatus() == null
          ? SagaStatus.COMPLETED : SagaStatus.valueOf(persisted.outcomeStatus());
      return new SagaResult(
          idempotencyKey, tenantId, disabledMembershipId, st, persisted.transferredCount(), true);
    }

    List<PendingOwnershipItem> items = pendingItems == null ? List.of() : List.copyOf(pendingItems);
    Instant effectiveAt = occurredAt == null ? Instant.now() : occurredAt;
    OffboardingPayload initial = new OffboardingPayload(
        idempotencyKey, tenantId, disabledMembershipId, replacementOwnerId, items,
        operatorMembershipId, effectiveAt.toString(), null, 0);

    SagaDefinition definition = buildDefinition();
    SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, idempotencyKey, toJson(initial)));
    keyOwnerTenants.putIfAbsent(idempotencyKey, tenantId);

    OffboardingPayload finalPayload = fromJson(instance.payloadJson(), OffboardingPayload.class);
    SagaStatus resultStatus = finalPayload.outcomeStatus() != null
        ? SagaStatus.valueOf(finalPayload.outcomeStatus())
        : (instance.status() == cc.ivera.alop.framework.saga.SagaStatus.COMPLETED
            ? SagaStatus.COMPLETED : SagaStatus.PENDING_TRANSFER_TASK);
    return new SagaResult(
        idempotencyKey, tenantId, disabledMembershipId, resultStatus,
        finalPayload.transferredCount(), false);
  }

  public Optional<SagaInstance> findSaga(long tenantId, String idempotencyKey) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, idempotencyKey));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition();
  }

  private SagaDefinition buildDefinition() {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_TRANSFER_OWNERSHIP,
            1,
            ctx -> {
              OffboardingPayload p = fromJson(ctx.payloadJson(), OffboardingPayload.class);
              List<PendingOwnershipItem> items = p.pendingItems() == null ? List.of() : p.pendingItems();
              if (items.isEmpty()) {
                return SagaStepResult.completedWithPayload(
                    toJson(p.withOutcome(SagaStatus.COMPLETED.name(), 0)));
              }
              if (p.replacementOwnerId() == null || p.replacementOwnerId() <= 0
                  || p.replacementOwnerId().equals(p.disabledMembershipId())) {
                return SagaStepResult.retryableFailure(SagaStatus.PENDING_TRANSFER_TASK.name());
              }
              Instant at = Instant.parse(p.occurredAt());
              int count = 0;
              for (PendingOwnershipItem item : items) {
                commandHandler.handle(new TransferOwnershipCommand(
                    p.tenantId(),
                    item.businessType(),
                    item.businessId(),
                    p.disabledMembershipId(),
                    p.replacementOwnerId(),
                    "membership_disabled_offboarding",
                    p.operatorMembershipId(),
                    at,
                    null));
                count++;
              }
              return SagaStepResult.completedWithPayload(
                  toJson(p.withOutcome(SagaStatus.COMPLETED.name(), count)));
            },
            ctx -> {
              OffboardingPayload p = fromJson(ctx.payloadJson(), OffboardingPayload.class);
              if (p.replacementOwnerId() != null && p.pendingItems() != null) {
                Instant at = Instant.parse(p.occurredAt());
                for (int i = p.pendingItems().size() - 1; i >= 0; i--) {
                  PendingOwnershipItem item = p.pendingItems().get(i);
                  commandHandler.handle(new TransferOwnershipCommand(
                      p.tenantId(),
                      item.businessType(),
                      item.businessId(),
                      p.replacementOwnerId(),
                      p.disabledMembershipId(),
                      "membership_offboarding_compensated",
                      p.operatorMembershipId(),
                      at,
                      null));
                }
              }
            }));
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable organization offboarding saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize organization offboarding payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize organization offboarding payload", ex);
    }
  }
}
