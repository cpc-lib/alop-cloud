package com.company.alop.file.application.saga;

import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.api.dto.PresignedUrlDto;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.api.event.FileScanCompletedEvent;
import com.company.alop.file.api.event.FileUploadedEvent;
import com.company.alop.file.application.assembler.FileDtoAssembler;
import com.company.alop.file.application.command.InitiateFileUploadCommand;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.application.service.ObjectStoragePresignPort;
import com.company.alop.file.application.service.VirusScanPort;
import com.company.alop.file.domain.policy.PresignedUrlPolicy;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Coordinates the multi-step upload lifecycle without holding distributed locks:
 * initiate metadata + quota reservation -> presigned PUT URL -> virus scan -> CAS completion.
 * Emits only metadata-only events (never file bytes) and fails closed on {@code PENDING} scans.
 */
public class FileUploadSagaCoordinator {

  public record UploadInitiationResult(FileObjectDto file, PresignedUrlDto uploadUrl) {}

  private final FileStorageService storageService;
  private final ObjectStoragePresignPort presignPort;
  private final VirusScanPort virusScanPort;
  private final Consumer<Object> eventSink;
  private final Clock clock;

  public FileUploadSagaCoordinator(
      FileStorageService storageService,
      ObjectStoragePresignPort presignPort,
      VirusScanPort virusScanPort,
      Consumer<Object> eventSink,
      Clock clock) {
    this.storageService = Objects.requireNonNull(storageService, "storageService must not be null");
    this.presignPort = Objects.requireNonNull(presignPort, "presignPort must not be null");
    this.virusScanPort = Objects.requireNonNull(virusScanPort, "virusScanPort must not be null");
    this.eventSink = eventSink == null ? evt -> {} : eventSink;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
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
    eventSink.accept(new FileUploadedEvent(
        UUID.randomUUID().toString(), dto.tenantId(), dto.id(), dto.bucket(),
        dto.objectKey(), dto.contentType(), dto.sizeBytes(), dto.sha256(), clock.instant()));
    return new UploadInitiationResult(dto, FileDtoAssembler.toDto(url));
  }

  public FileObjectDto scanAndFinalize(long tenantId, long fileId) throws SQLException {
    FileStorageService.FileObjectRecord current = storageService.findFileForTenant(tenantId, fileId);
    VirusScanPort.ScanOutcome outcome = virusScanPort.scanObject(
        current.bucket(), current.objectKey(), current.sha256());
    String status = outcome == null || outcome.status() == null
        ? VirusScanStatus.PENDING.name()
        : outcome.status().trim().toUpperCase();
    if ("CLEAN".equals(status) || "INFECTED".equals(status)) {
      FileStorageService.FileObjectRecord updated = storageService.completeUpload(
          tenantId, fileId, status, current.version());
      FileObjectDto dto = FileDtoAssembler.toDto(updated);
      eventSink.accept(new FileScanCompletedEvent(
          UUID.randomUUID().toString(), dto.tenantId(), dto.id(),
          dto.virusScanStatus(), dto.status(),
          outcome.detail() == null ? "" : outcome.detail(),
          dto.version(), clock.instant()));
      return dto;
    }
    // Fail closed: unconfigured or unreachable scanner leaves file PENDING and not downloadable.
    return FileDtoAssembler.toDto(current);
  }
}
