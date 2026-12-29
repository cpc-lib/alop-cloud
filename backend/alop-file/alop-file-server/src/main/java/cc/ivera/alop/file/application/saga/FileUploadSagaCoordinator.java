package cc.ivera.alop.file.application.saga;

import cc.ivera.alop.file.api.dto.FileObjectDto;
import cc.ivera.alop.file.api.dto.PresignedUrlDto;
import cc.ivera.alop.file.api.enums.VirusScanStatus;
import cc.ivera.alop.file.api.event.FileScanCompletedEvent;
import cc.ivera.alop.file.api.event.FileUploadedEvent;
import cc.ivera.alop.file.application.assembler.FileDtoAssembler;
import cc.ivera.alop.file.application.command.InitiateFileUploadCommand;
import cc.ivera.alop.file.application.service.FileStorageService;
import cc.ivera.alop.file.application.service.ObjectStoragePresignPort;
import cc.ivera.alop.file.application.service.VirusScanPort;
import cc.ivera.alop.file.domain.policy.PresignedUrlPolicy;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.sql.DataSource;

/**
 * Durable lock-free Saga coordinating file upload initiation, presign, virus scan, and CAS
 * finalization via {@link DurableSagaExecutor}. Fails closed on {@code PENDING}/{@code UNKNOWN}
 * virus scans and never emits raw file bytes.
 */
public class FileUploadSagaCoordinator {

  public static final String SAGA_TYPE = "file.upload_lifecycle";
  public static final String STEP_INITIATE_AND_PRESIGN = "initiate_upload_and_presign";
  public static final String STEP_SCAN_AND_FINALIZE = "scan_and_finalize_file";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  public record UploadInitiationResult(FileObjectDto file, PresignedUrlDto uploadUrl) {}

  public record FileUploadPayload(long tenantId, long fileId) {}

  private final FileStorageService storageService;
  private final ObjectStoragePresignPort presignPort;
  private final VirusScanPort virusScanPort;
  private final Consumer<Object> eventSink;
  private final Clock clock;
  private final DataSource dataSource;
  private final SagaStore sagaStore;
  private final DurableSagaExecutor sagaExecutor;

  public FileUploadSagaCoordinator(
      FileStorageService storageService,
      ObjectStoragePresignPort presignPort,
      VirusScanPort virusScanPort,
      Consumer<Object> eventSink,
      Clock clock,
      DataSource dataSource,
      SagaStore sagaStore,
      DurableSagaExecutor sagaExecutor) {
    this.storageService = Objects.requireNonNull(storageService, "storageService must not be null");
    this.presignPort = Objects.requireNonNull(presignPort, "presignPort must not be null");
    this.virusScanPort = Objects.requireNonNull(virusScanPort, "virusScanPort must not be null");
    this.eventSink = eventSink == null ? evt -> {} : eventSink;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
    this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
  }

  public UploadInitiationResult initiateAndPresign(InitiateFileUploadCommand command, int expiresSeconds)
      throws SQLException {
    Objects.requireNonNull(command, "command must not be null");
    int ttl = PresignedUrlPolicy.clampTtlSeconds(expiresSeconds);
    FileStorageService.FileObjectRecord created = storageService.initiateUpload(
        command.tenantId(), command.userId(), command.bucket(), command.originalName(),
        command.contentType(), command.sizeBytes(), command.sha256());
    FileObjectDto dto = FileDtoAssembler.toDto(created);
    ObjectStoragePresignPort.PresignedUrl url = presignPort.presignPut(
        dto.bucket(), dto.objectKey(), dto.contentType(), ttl);
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      SagaInstance instance = sagaStore.createIfAbsent(
          conn, dto.tenantId(), SAGA_TYPE, uploadSagaKey(dto.id()),
          toJson(new FileUploadPayload(dto.tenantId(), dto.id())), now);
      sagaStore.saveStep(conn, new SagaStepRecord(
          instance.id(), dto.tenantId(), STEP_INITIATE_AND_PRESIGN, 1,
          SagaStepStatus.SUCCEEDED, 1, null, now));
    }
    eventSink.accept(new FileUploadedEvent(
        UUID.randomUUID().toString(), dto.tenantId(), dto.id(), dto.bucket(),
        dto.objectKey(), dto.contentType(), dto.sizeBytes(), dto.sha256(), now));
    return new UploadInitiationResult(dto, FileDtoAssembler.toDto(url));
  }

  public FileObjectDto scanAndFinalize(long tenantId, long fileId) throws SQLException {
    AtomicReference<FileObjectDto> resultRef = new AtomicReference<>();
    AtomicReference<SQLException> sqlErr = new AtomicReference<>();
    SagaDefinition definition = buildDefinition(resultRef, sqlErr);
    String sagaKey = uploadSagaKey(fileId);
    try (Connection conn = dataSource.getConnection()) {
      sagaExecutor.advance(
          conn, definition, tenantId, sagaKey,
          toJson(new FileUploadPayload(tenantId, fileId)));
    }
    if (sqlErr.get() != null) {
      throw sqlErr.get();
    }
    if (resultRef.get() != null) {
      return resultRef.get();
    }
    return FileDtoAssembler.toDto(storageService.findFileForTenant(tenantId, fileId));
  }

  public Optional<SagaInstance> findSaga(long tenantId, long fileId) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      return sagaStore.findByKey(conn, tenantId, SAGA_TYPE, uploadSagaKey(fileId));
    }
  }

  public SagaDefinition recoveryDefinition() {
    return buildDefinition(new AtomicReference<>(), new AtomicReference<>());
  }

  public static String uploadSagaKey(long fileId) {
    return "file-upload:" + fileId;
  }

  private SagaDefinition buildDefinition(
      AtomicReference<FileObjectDto> resultRef, AtomicReference<SQLException> sqlErr) {
    return SagaDefinition.of(
        SAGA_TYPE,
        new SagaDefinition.Step(
            STEP_INITIATE_AND_PRESIGN,
            1,
            ctx -> SagaStepResult.completed(),
            null),
        new SagaDefinition.Step(
            STEP_SCAN_AND_FINALIZE,
            2,
            ctx -> {
              FileUploadPayload p = fromJson(ctx.payloadJson(), FileUploadPayload.class);
              try {
                FileStorageService.FileObjectRecord current =
                    storageService.findFileForTenant(p.tenantId(), p.fileId());
                VirusScanPort.ScanOutcome outcome = virusScanPort.scanObject(
                    current.bucket(), current.objectKey(), current.sha256());
                String status = outcome == null || outcome.status() == null
                    ? VirusScanStatus.PENDING.name()
                    : outcome.status().trim().toUpperCase();
                if ("CLEAN".equals(status) || "INFECTED".equals(status)) {
                  FileStorageService.FileObjectRecord updated = storageService.completeUpload(
                      p.tenantId(), p.fileId(), status, current.version());
                  FileObjectDto dto = FileDtoAssembler.toDto(updated);
                  resultRef.set(dto);
                  eventSink.accept(new FileScanCompletedEvent(
                      UUID.randomUUID().toString(), dto.tenantId(), dto.id(),
                      dto.virusScanStatus(), dto.status(),
                      outcome.detail() == null ? "" : outcome.detail(),
                      dto.version(), clock.instant()));
                  return SagaStepResult.completed();
                }
                resultRef.set(FileDtoAssembler.toDto(current));
                if ("PENDING".equals(status)) {
                  // Fail closed: keep file PENDING and schedule recovery retry rather than opening download.
                  return SagaStepResult.retryableFailure("VIRUS_SCAN_PENDING");
                }
                return SagaStepResult.unknown("Uncertain virus scan outcome: " + status);
              } catch (SQLException ex) {
                sqlErr.set(ex);
                return SagaStepResult.retryableFailure(ex.getMessage());
              }
            },
            null));
  }

  private static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to serialize file upload saga payload", ex);
    }
  }

  private static <T> T fromJson(String json, Class<T> type) {
    try {
      return OBJECT_MAPPER.readValue(json, type);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Failed to deserialize file upload saga payload", ex);
    }
  }
}
