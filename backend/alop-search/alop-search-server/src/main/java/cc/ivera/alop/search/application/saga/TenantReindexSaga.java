package cc.ivera.alop.search.application.saga;

import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.search.api.dto.ReindexJobDto;
import cc.ivera.alop.search.application.assembler.SearchDocumentAssembler;
import cc.ivera.alop.search.application.command.StartReindexCommand;
import cc.ivera.alop.search.domain.model.TenantIndexNamespace;
import cc.ivera.alop.search.domain.model.VersionedSearchDocument;
import cc.ivera.alop.search.domain.policy.TenantIsolationPolicy;
import cc.ivera.alop.search.domain.reindex.ReindexJob;
import cc.ivera.alop.search.domain.repository.SearchDocumentRepository;
import cc.ivera.alop.search.infrastructure.integration.SearchIndexGateway;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

/**
 * Durable Saga orchestrating a tenant-isolated versioned search index rebuild into a new
 * generation namespace, followed by an atomic alias switch through {@link DurableSagaExecutor}.
 * Crash recovery resumes directly at alias switch without re-indexing already settled documents.
 */
public class TenantReindexSaga {

  public static final int DEFAULT_REINDEX_LIMIT = 500;
  public static final String SAGA_TYPE = "search.tenant_reindex";
  public static final String STEP_INDEX_SNAPSHOT = "snapshot_and_index_documents";
  public static final String STEP_SWITCH_ALIAS = "switch_index_alias";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record ReindexPayload(
      String jobId,
      long tenantId,
      String docType,
      long targetGeneration,
      long appliedCount,
      long staleRejectedCount) {

    ReindexPayload withCounts(long applied, long staleRejected) {
      return new ReindexPayload(jobId, tenantId, docType, targetGeneration, applied, staleRejected);
    }
  }

  private final SearchDocumentRepository sourceRepository;
  private final SearchIndexGateway indexGateway;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public TenantReindexSaga(
      SearchDocumentRepository sourceRepository,
      SearchIndexGateway indexGateway,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.sourceRepository = Objects.requireNonNull(sourceRepository, "sourceRepository must not be null");
    this.indexGateway = Objects.requireNonNull(indexGateway, "indexGateway must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public ReindexJobDto execute(StartReindexCommand command) {
    Objects.requireNonNull(command, "command must not be null");
    TenantIndexNamespace namespace = TenantIndexNamespace.forDocType(
        command.tenantId(), command.docType(), command.targetGeneration());
    String sagaKey = reindexSagaKey(command.docType(), command.targetGeneration());
    String jobId = "reindex-" + sagaKey;
    ReindexJob job = new ReindexJob(jobId, command.tenantId(), namespace, command.docType());
    job.start(clock.instant());

    AtomicReference<String> errorRef = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(errorRef);
    ReindexPayload initial = new ReindexPayload(
        jobId, command.tenantId(), command.docType(), command.targetGeneration(), 0L, 0L);

    SagaInstance finished = withConnection(conn -> sagaExecutor.advance(
        conn, definition, command.tenantId(), sagaKey, toJson(initial)));
    ReindexPayload latest = fromJson(finished.payloadJson(), ReindexPayload.class);
    job.recordProcessed(latest.appliedCount(), latest.staleRejectedCount());

    if (finished.status() == SagaStatus.COMPLETED) {
      job.beginSwitch();
      job.complete(clock.instant());
    } else {
      String msg = errorRef.get() != null ? errorRef.get() : finished.lastError();
      job.fail(msg == null ? finished.status().name() : msg, clock.instant());
    }
    return SearchDocumentAssembler.toDto(job);
  }

  public Optional<SagaInstance> findSaga(long tenantId, String docType, long targetGeneration) {
    return withConnection(conn ->
        sagaStore.findByKey(conn, tenantId, SAGA_TYPE, reindexSagaKey(docType, targetGeneration)));
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>());
  }

  public static String reindexSagaKey(String docType, long targetGeneration) {
    return docType.trim().toUpperCase() + ":gen-" + targetGeneration;
  }

  private SagaDefinition buildDefinition(AtomicReference<String> errorRef) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_INDEX_SNAPSHOT,
            1,
            ctx -> {
              ReindexPayload p = fromJson(ctx.payloadJson(), ReindexPayload.class);
              TenantIndexNamespace namespace = TenantIndexNamespace.forDocType(
                  p.tenantId(), p.docType(), p.targetGeneration());
              try {
                List<VersionedSearchDocument> snapshot = sourceRepository
                    .search(p.tenantId(), p.docType(), null, DEFAULT_REINDEX_LIMIT)
                    .stream()
                    .map(SearchDocumentAssembler::toDomain)
                    .toList();
                long applied = 0L;
                long staleRejected = 0L;
                for (VersionedSearchDocument doc : snapshot) {
                  TenantIsolationPolicy.assertDocumentBelongsToTenant(p.tenantId(), doc);
                  if (indexGateway.indexVersioned(namespace, doc)) {
                    applied++;
                  } else {
                    staleRejected++;
                  }
                }
                return SagaStepResult.completedWithPayload(toJson(p.withCounts(applied, staleRejected)));
              } catch (RuntimeException ex) {
                errorRef.set(ex.getMessage());
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            null),
        new SagaDefinition.Step(
            STEP_SWITCH_ALIAS,
            2,
            ctx -> {
              ReindexPayload p = fromJson(ctx.payloadJson(), ReindexPayload.class);
              TenantIndexNamespace namespace = TenantIndexNamespace.forDocType(
                  p.tenantId(), p.docType(), p.targetGeneration());
              try {
                indexGateway.switchAlias(namespace);
                return SagaStepResult.completed();
              } catch (RuntimeException ex) {
                errorRef.set(ex.getMessage());
                if (ex.getMessage() != null && ex.getMessage().toUpperCase().contains("UNKNOWN")) {
                  return SagaStepResult.unknown(ex.getMessage());
                }
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            null));
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }

  private <T> T withConnection(ConnectionWork<T> work) {
    try (Connection connection = dataSource.getConnection()) {
      return work.run(connection);
    } catch (SQLException ex) {
      throw new IllegalStateException("Durable search reindex saga error: " + ex.getMessage(), ex);
    }
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize reindex saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize reindex saga payload", ex);
    }
  }
}
