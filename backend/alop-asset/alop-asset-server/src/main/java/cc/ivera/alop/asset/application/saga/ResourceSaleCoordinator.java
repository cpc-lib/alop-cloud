package cc.ivera.alop.asset.application.saga;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepRecord;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStepStatus;
import cc.ivera.alop.framework.saga.SagaStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable lock-free Saga coordinator for reserving a sellable ResourceUnit and confirming sale
 * transfer via {@link DurableSagaExecutor}, with optimistic-CAS reverse compensation on failure.
 */
public final class ResourceSaleCoordinator {

  public static final String SAGA_TYPE = "asset.resource_sale";
  public static final String STEP_RESERVE_SALE = "reserve_resource_for_sale";
  public static final String STEP_CONFIRM_SOLD = "confirm_resource_sold";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record ResourceSalePayload(
      String sagaId,
      long tenantId,
      long resourceUnitId,
      String listingNo,
      int expectedVersion,
      Long buyerCustomerId) {

    ResourceSalePayload withReservedVersion(int nextVersion) {
      return new ResourceSalePayload(
          sagaId, tenantId, resourceUnitId, listingNo, nextVersion, buyerCustomerId);
    }
  }

  private final AssetHierarchyService hierarchyService;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public ResourceSaleCoordinator(
      AssetHierarchyService hierarchyService,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public ResourceSaleSagaState reserve(
      String sagaId, long tenantId, long resourceUnitId, String listingNo, int expectedVersion)
      throws SQLException {
    hierarchyService.reserveResourceForSale(tenantId, resourceUnitId, expectedVersion);
    Instant now = clock.instant();
    int nextVersion = expectedVersion + 1;
    try (Connection conn = dataSource.getConnection()) {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, tenantId, SAGA_TYPE, sagaId,
          toJson(new ResourceSalePayload(sagaId, tenantId, resourceUnitId, listingNo, nextVersion, null)),
          now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), tenantId, STEP_RESERVE_SALE, 1, SagaStepStatus.SUCCEEDED, 1, null, now));
    }
    return new ResourceSaleSagaState(
        sagaId, tenantId, resourceUnitId, listingNo, nextVersion,
        ResourceSaleSagaStatus.RESERVED, null, now);
  }

  public ResourceSaleSagaState confirmSold(ResourceSaleSagaState current, Long buyerCustomerId)
      throws SQLException {
    Objects.requireNonNull(current, "current must not be null");
    if (current.status() != ResourceSaleSagaStatus.RESERVED) {
      throw new IllegalStateException("INVALID_SAGA_STATE_TRANSITION");
    }
    AtomicInteger newVersion = new AtomicInteger(current.expectedVersion());
    AtomicReference<SQLException> sqlErr = new AtomicReference<>();
    AtomicReference<BusinessException> bizErr = new AtomicReference<>();

    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_RESERVE_SALE, 1, ctx -> SagaStepResult.completed(),
            ctx -> releaseInCompensation(current.tenantId(), current.resourceUnitId(), current.expectedVersion())),
        new SagaDefinition.Step(
            STEP_CONFIRM_SOLD, 2,
            ctx -> {
              try {
                var snapshot = hierarchyService.markResourceSold(
                    current.tenantId(), current.resourceUnitId(), current.expectedVersion(),
                    current.listingNo(), buyerCustomerId);
                newVersion.set(snapshot.newVersion());
                return SagaStepResult.completed();
              } catch (SQLException ex) {
                sqlErr.set(ex);
                return SagaStepResult.retryableFailure(ex.getMessage());
              } catch (BusinessException ex) {
                bizErr.set(ex);
                return SagaStepResult.compensate(ex.error().code());
              }
            },
            null));

    try (Connection conn = dataSource.getConnection()) {
      sagaExecutor.advance(
          conn, definition, current.tenantId(), current.sagaId(),
          toJson(new ResourceSalePayload(
              current.sagaId(), current.tenantId(), current.resourceUnitId(),
              current.listingNo(), current.expectedVersion(), buyerCustomerId)));
    }
    if (sqlErr.get() != null) {
      throw sqlErr.get();
    }
    if (bizErr.get() != null) {
      throw bizErr.get();
    }
    return new ResourceSaleSagaState(
        current.sagaId(), current.tenantId(), current.resourceUnitId(), current.listingNo(),
        newVersion.get(), ResourceSaleSagaStatus.SOLD_CONFIRMED, null, clock.instant());
  }

  public ResourceSaleSagaState compensateRelease(ResourceSaleSagaState current, String reason)
      throws SQLException {
    Objects.requireNonNull(current, "current must not be null");
    if (current.status() != ResourceSaleSagaStatus.RESERVED) {
      return current;
    }
    AtomicReference<BusinessException> bizErr = new AtomicReference<>();
    AtomicReference<SQLException> sqlErr = new AtomicReference<>();
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_RESERVE_SALE, 1, ctx -> SagaStepResult.completed(),
            ctx -> {
              try {
                hierarchyService.releaseResourceFromSale(
                    current.tenantId(), current.resourceUnitId(), current.expectedVersion());
              } catch (BusinessException ex) {
                bizErr.set(ex);
                throw ex;
              } catch (SQLException ex) {
                sqlErr.set(ex);
                throw new IllegalStateException("Release sale SQL failure", ex);
              }
            }),
        new SagaDefinition.Step(STEP_CONFIRM_SOLD, 2, ctx -> SagaStepResult.completed(), null));

    SagaInstance compensated;
    try (Connection conn = dataSource.getConnection()) {
      compensated = sagaExecutor.compensate(conn, definition, current.tenantId(), current.sagaId());
    }
    if (sqlErr.get() != null) {
      throw sqlErr.get();
    }
    if (bizErr.get() != null) {
      return new ResourceSaleSagaState(
          current.sagaId(), current.tenantId(), current.resourceUnitId(), current.listingNo(),
          current.expectedVersion(), ResourceSaleSagaStatus.FAILED, bizErr.get().error().code(),
          clock.instant());
    }
    ResourceSaleSagaStatus target = compensated.status() == SagaStatus.COMPENSATED
        ? ResourceSaleSagaStatus.COMPENSATED : ResourceSaleSagaStatus.FAILED;
    return new ResourceSaleSagaState(
        current.sagaId(), current.tenantId(), current.resourceUnitId(), current.listingNo(),
        current.expectedVersion() + 1, target, reason, clock.instant());
  }

  public Optional<SagaInstance> findSaga(long tenantId, String sagaId) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      return sagaStore.findByKey(conn, tenantId, SAGA_TYPE, sagaId);
    }
  }

  public SagaDefinition recoveryDefinition() {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_RESERVE_SALE,
            1,
            ctx -> {
              ResourceSalePayload p = fromJson(ctx.payloadJson(), ResourceSalePayload.class);
              try {
                hierarchyService.reserveResourceForSale(p.tenantId(), p.resourceUnitId(), p.expectedVersion());
                return SagaStepResult.completedWithPayload(toJson(p.withReservedVersion(p.expectedVersion() + 1)));
              } catch (SQLException ex) {
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            ctx -> {
              ResourceSalePayload p = fromJson(ctx.payloadJson(), ResourceSalePayload.class);
              releaseInCompensation(p.tenantId(), p.resourceUnitId(), p.expectedVersion());
            }),
        new SagaDefinition.Step(
            STEP_CONFIRM_SOLD,
            2,
            ctx -> {
              ResourceSalePayload p = fromJson(ctx.payloadJson(), ResourceSalePayload.class);
              if (p.buyerCustomerId() == null) {
                return SagaStepResult.compensate("ORPHANED_SALE_RESERVATION_AFTER_CRASH");
              }
              try {
                hierarchyService.markResourceSold(
                    p.tenantId(), p.resourceUnitId(), p.expectedVersion(),
                    p.listingNo(), p.buyerCustomerId());
                return SagaStepResult.completed();
              } catch (SQLException ex) {
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            null));
  }

  private void releaseInCompensation(long tenantId, long resourceUnitId, int expectedVersion) {
    try {
      hierarchyService.releaseResourceFromSale(tenantId, resourceUnitId, expectedVersion);
    } catch (SQLException ex) {
      throw new IllegalStateException("Release resource sale failed", ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize resource sale saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize resource sale saga payload", ex);
    }
  }
}
