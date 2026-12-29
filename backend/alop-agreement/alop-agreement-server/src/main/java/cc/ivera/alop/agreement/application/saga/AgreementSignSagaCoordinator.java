package cc.ivera.alop.agreement.application.saga;

import cc.ivera.alop.agreement.domain.model.AgreementErrors;
import cc.ivera.alop.agreement.domain.repository.AgreementSignSagaRepository;
import cc.ivera.alop.agreement.domain.saga.AgreementSignSaga;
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
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Durable Agreement Sign Saga coordinator (ADR-006): Asset {@code CommitReservation} → Agreement
 * {@code SIGNED}.
 *
 * <p>Driven by {@link DurableSagaExecutor} over {@code saga_instance}/{@code saga_step} in lockstep
 * with {@link AgreementSignSagaRepository}. Local sign failure triggers reverse compensation
 * calling idempotent {@code releaseCommittedReservation}; {@code UNKNOWN} asset commit outcomes
 * park in {@link SagaStatus#MANUAL_INTERVENTION} and are never blindly retried (resolved only via
 * explicit status query).
 */
public class AgreementSignSagaCoordinator {

  public static final String SAGA_TYPE = "agreement.sign";
  public static final String STEP_COMMIT_ASSET = "commit_asset_reservation";
  public static final String STEP_COMMIT_LOCAL = "commit_local_agreement_sign";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record SignSagaPayload(
      long tenantId,
      long agreementId,
      long reservationId,
      String requestId) {}

  private final AgreementSignSagaRepository sagaRepository;
  private final ReservationCommitPort reservationPort;
  private final LongSupplier idGenerator;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public AgreementSignSagaCoordinator(
      AgreementSignSagaRepository sagaRepository,
      ReservationCommitPort reservationPort,
      LongSupplier idGenerator,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.sagaRepository = Objects.requireNonNull(sagaRepository, "sagaRepository must not be null");
    this.reservationPort = Objects.requireNonNull(reservationPort, "reservationPort must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public AgreementSignSaga startOrResume(
      long tenantId, long agreementId, long reservationId, String requestId, Instant now) {
    AgreementSignSaga saga = sagaRepository.findByRequestId(tenantId, requestId)
        .orElseGet(() -> {
          AgreementSignSaga created = AgreementSignSaga.start(
              idGenerator.getAsLong(), tenantId, agreementId, reservationId, requestId, now);
          sagaRepository.create(created);
          return created;
        });
    withConnection(conn -> sagaStore.createIfAbsent(
        conn, tenantId, SAGA_TYPE, requestId,
        toJson(new SignSagaPayload(tenantId, agreementId, reservationId, requestId)), now));
    return saga;
  }

  /**
   * Advances Asset commit / {@code UNKNOWN} query resolution durably; never blindly retries
   * {@code commitReservation} when the outcome is {@code UNKNOWN}.
   */
  public AgreementSignSaga advance(AgreementSignSaga saga, Instant now) {
    Objects.requireNonNull(saga, "saga must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (saga.status() == AgreementSignSaga.Status.PREPARING) {
      saga.requestAssetCommit(now);
      ReservationCommitPort.Result result = reservationPort.commitReservation(
          saga.tenantId(), saga.reservationId(), saga.agreementId(), saga.requestId());
      switch (result) {
        case COMMITTED -> {
          saga.resolveAssetCommitted(now);
          persistStep1Status(saga, SagaStepStatus.SUCCEEDED, null, now, null);
        }
        case UNKNOWN -> {
          saga.markAssetCommitUnknown("ASSET_COMMIT_UNKNOWN", now);
          persistStep1Status(
              saga, SagaStepStatus.UNKNOWN, "ASSET_COMMIT_UNKNOWN", now,
              SagaStatus.MANUAL_INTERVENTION);
        }
        case FAILED -> {
          saga.markAssetCommitUnknown("ASSET_COMMIT_FAILED", now);
          saga.resolveAssetNotApplied("ASSET_COMMIT_FAILED", now);
          persistStep1Status(
              saga, SagaStepStatus.FAILED, "ASSET_COMMIT_FAILED", now, SagaStatus.COMPENSATED);
        }
      }
      sagaRepository.save(saga);
      return saga;
    }
    if (saga.status() == AgreementSignSaga.Status.ASSET_COMMIT_UNKNOWN) {
      // Resolve strictly via query; never blind-retry commitReservation.
      ReservationCommitPort.Result query = reservationPort.queryCommitStatus(
          saga.tenantId(), saga.reservationId(), saga.requestId());
      if (query == ReservationCommitPort.Result.COMMITTED) {
        saga.resolveAssetCommitted(now);
        persistStep1Status(saga, SagaStepStatus.SUCCEEDED, null, now, SagaStatus.RUNNING);
      } else if (query == ReservationCommitPort.Result.FAILED) {
        saga.resolveAssetNotApplied("ASSET_NOT_COMMITTED", now);
        persistStep1Status(
            saga, SagaStepStatus.FAILED, "ASSET_NOT_COMMITTED", now, SagaStatus.COMPENSATED);
      }
      sagaRepository.save(saga);
      return saga;
    }
    if (saga.status() == AgreementSignSaga.Status.ASSET_COMMIT_REQUESTED) {
      saga.retryAssetCommit(now);
      sagaRepository.save(saga);
    }
    return saga;
  }

  /**
   * Drives local agreement commit via {@link DurableSagaExecutor}. On local failure, automatically
   * runs Step 1's reverse compensation calling idempotent {@code releaseCommittedReservation}.
   */
  public boolean commitLocalSign(AgreementSignSaga saga, Runnable localCommit, Instant now) {
    Objects.requireNonNull(saga, "saga must not be null");
    Objects.requireNonNull(localCommit, "localCommit must not be null");
    Objects.requireNonNull(now, "now must not be null");
    if (saga.status() != AgreementSignSaga.Status.ASSET_COMMITTED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }

    AtomicBoolean localFailed = new AtomicBoolean(false);
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_COMMIT_ASSET,
            1,
            ctx -> SagaStepResult.completed(),
            ctx -> {
              reservationPort.releaseCommittedReservation(
                  saga.tenantId(), saga.reservationId(), saga.requestId());
              if (saga.status() == AgreementSignSaga.Status.COMPENSATING) {
                saga.markCompensated(now);
                sagaRepository.save(saga);
              }
            }),
        new SagaDefinition.Step(
            STEP_COMMIT_LOCAL,
            2,
            ctx -> {
              try {
                localCommit.run();
                saga.markSigned(now);
                sagaRepository.save(saga);
                return SagaStepResult.completed();
              } catch (RuntimeException ex) {
                localFailed.set(true);
                saga.markLocalCommitFailed(ex.getMessage(), now);
                sagaRepository.save(saga);
                return SagaStepResult.compensate(
                    ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
              }
            },
            null));

    SagaInstance result = withConnection(conn -> {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, saga.tenantId(), SAGA_TYPE, saga.requestId(),
          toJson(new SignSagaPayload(
              saga.tenantId(), saga.agreementId(), saga.reservationId(), saga.requestId())),
          now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), saga.tenantId(), STEP_COMMIT_ASSET, 1,
          SagaStepStatus.SUCCEEDED, 1, null, now));
      return sagaExecutor.advance(
          conn, definition, saga.tenantId(), saga.requestId(), instance.payloadJson());
    });
    return !localFailed.get() && result.status() == SagaStatus.COMPLETED;
  }

  /**
   * End-to-end durable execution of both steps ({@code commit_asset_reservation} →
   * {@code commit_local_agreement_sign}) through {@link DurableSagaExecutor}.
   */
  public SagaInstance executeSign(
      long tenantId,
      long agreementId,
      long reservationId,
      String requestId,
      Runnable localCommit,
      Instant now) {
    Objects.requireNonNull(localCommit, "localCommit must not be null");
    Objects.requireNonNull(now, "now must not be null");
    AgreementSignSaga domainSaga = startOrResume(tenantId, agreementId, reservationId, requestId, now);
    SagaDefinition definition = SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_COMMIT_ASSET,
            1,
            ctx -> {
              if (domainSaga.status() == AgreementSignSaga.Status.PREPARING) {
                domainSaga.requestAssetCommit(now);
              }
              ReservationCommitPort.Result res = reservationPort.commitReservation(
                  tenantId, reservationId, agreementId, requestId);
              if (res == ReservationCommitPort.Result.COMMITTED) {
                domainSaga.resolveAssetCommitted(now);
                sagaRepository.save(domainSaga);
                return SagaStepResult.completed();
              }
              if (res == ReservationCommitPort.Result.UNKNOWN) {
                domainSaga.markAssetCommitUnknown("ASSET_COMMIT_UNKNOWN", now);
                sagaRepository.save(domainSaga);
                return SagaStepResult.unknown("ASSET_COMMIT_UNKNOWN");
              }
              domainSaga.markAssetCommitUnknown("ASSET_COMMIT_FAILED", now);
              domainSaga.resolveAssetNotApplied("ASSET_COMMIT_FAILED", now);
              sagaRepository.save(domainSaga);
              return SagaStepResult.compensate("ASSET_COMMIT_FAILED");
            },
            ctx -> {
              reservationPort.releaseCommittedReservation(tenantId, reservationId, requestId);
              if (domainSaga.status() == AgreementSignSaga.Status.COMPENSATING) {
                domainSaga.markCompensated(now);
                sagaRepository.save(domainSaga);
              }
            }),
        new SagaDefinition.Step(
            STEP_COMMIT_LOCAL,
            2,
            ctx -> {
              try {
                localCommit.run();
                if (domainSaga.status() == AgreementSignSaga.Status.ASSET_COMMITTED) {
                  domainSaga.markSigned(now);
                  sagaRepository.save(domainSaga);
                }
                return SagaStepResult.completed();
              } catch (RuntimeException ex) {
                if (domainSaga.status() == AgreementSignSaga.Status.ASSET_COMMITTED) {
                  domainSaga.markLocalCommitFailed(ex.getMessage(), now);
                  sagaRepository.save(domainSaga);
                }
                return SagaStepResult.compensate(
                    ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
              }
            },
            null));

    return withConnection(conn -> sagaExecutor.advance(
        conn, definition, tenantId, requestId,
        toJson(new SignSagaPayload(tenantId, agreementId, reservationId, requestId))));
  }

  public void compensate(AgreementSignSaga saga, Instant now) {
    if (saga.status() != AgreementSignSaga.Status.COMPENSATING) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGN_SAGA_INVALID);
    }
    SagaDefinition definition = recoveryDefinition();
    withConnection(conn -> {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, saga.tenantId(), SAGA_TYPE, saga.requestId(),
          toJson(new SignSagaPayload(
              saga.tenantId(), saga.agreementId(), saga.reservationId(), saga.requestId())),
          now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), saga.tenantId(), STEP_COMMIT_ASSET, 1,
          SagaStepStatus.SUCCEEDED, 1, null, now));
      return sagaExecutor.compensate(conn, definition, saga.tenantId(), saga.requestId());
    });
    if (saga.status() == AgreementSignSaga.Status.COMPENSATING) {
      saga.markCompensated(now);
      sagaRepository.save(saga);
    }
  }

  public Optional<SagaInstance> findDurableSaga(long tenantId, String requestId) {
    return withConnection(conn -> sagaStore.findByKey(conn, tenantId, SAGA_TYPE, requestId));
  }

  /** Returns the durable {@link SagaDefinition} for registration in {@code SagaRecoveryJob}. */
  public SagaDefinition recoveryDefinition() {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_COMMIT_ASSET,
            1,
            ctx -> {
              SignSagaPayload p = fromJson(ctx.payloadJson(), SignSagaPayload.class);
              ReservationCommitPort.Result status = reservationPort.queryCommitStatus(
                  p.tenantId(), p.reservationId(), p.requestId());
              if (status == ReservationCommitPort.Result.COMMITTED) {
                return SagaStepResult.completed();
              }
              if (status == ReservationCommitPort.Result.FAILED) {
                return SagaStepResult.compensate("ASSET_NOT_COMMITTED");
              }
              return SagaStepResult.unknown("ASSET_COMMIT_UNKNOWN");
            },
            ctx -> {
              SignSagaPayload p = fromJson(ctx.payloadJson(), SignSagaPayload.class);
              reservationPort.releaseCommittedReservation(
                  p.tenantId(), p.reservationId(), p.requestId());
              sagaRepository.findByRequestId(p.tenantId(), p.requestId()).ifPresent(domainSaga -> {
                if (domainSaga.status() == AgreementSignSaga.Status.COMPENSATING) {
                  domainSaga.markCompensated(Instant.now());
                  sagaRepository.save(domainSaga);
                }
              });
            }),
        new SagaDefinition.Step(
            STEP_COMMIT_LOCAL,
            2,
            ctx -> {
              SignSagaPayload p = fromJson(ctx.payloadJson(), SignSagaPayload.class);
              Optional<AgreementSignSaga> domain =
                  sagaRepository.findByRequestId(p.tenantId(), p.requestId());
              if (domain.isPresent() && domain.get().status() == AgreementSignSaga.Status.SIGNED) {
                return SagaStepResult.completed();
              }
              return SagaStepResult.compensate("ORPHANED_ASSET_COMMIT_AFTER_CRASH");
            },
            null));
  }

  private void persistStep1Status(
      AgreementSignSaga saga,
      SagaStepStatus stepStatus,
      String error,
      Instant now,
      SagaStatus targetInstanceStatus) {
    withConnection(conn -> {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, saga.tenantId(), SAGA_TYPE, saga.requestId(),
          toJson(new SignSagaPayload(
              saga.tenantId(), saga.agreementId(), saga.reservationId(), saga.requestId())),
          now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), saga.tenantId(), STEP_COMMIT_ASSET, 1,
          stepStatus, instance.attemptCount() + 1, error, now));
      if (targetInstanceStatus != null && instance.status() != targetInstanceStatus) {
        sagaStore.transition(conn, saga.tenantId(), instance.id(),
            instance.status(), targetInstanceStatus, instance.attemptCount() + 1,
            error, null, now);
      }
      return null;
    });
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable agreement sign saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize agreement sign saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize agreement sign saga payload", ex);
    }
  }
}
