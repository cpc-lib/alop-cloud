package com.company.alop.file.interfaces.mq;

import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.api.event.FileScanCompletedEvent;
import com.company.alop.file.application.assembler.FileDtoAssembler;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Idempotent handler for inbound virus scan result events.
 * Duplicate or stale terminal results are ignored without corrupting aggregate state.
 */
public class FileScanResultListener {

  public enum ProcessOutcome {
    APPLIED,
    IGNORED_PENDING,
    IGNORED_ALREADY_FINAL,
    IGNORED_VERSION_CONFLICT
  }

  private final FileStorageService storageService;

  public FileScanResultListener(FileStorageService storageService) {
    this.storageService = Objects.requireNonNull(storageService, "storageService must not be null");
  }

  public ProcessOutcome onScanResult(FileScanCompletedEvent event) throws SQLException {
    Objects.requireNonNull(event, "event must not be null");
    VirusScanStatus incoming = event.scanStatus();
    if (incoming == null || !incoming.isTerminal()) {
      return ProcessOutcome.IGNORED_PENDING;
    }
    FileStorageService.FileObjectRecord current =
        storageService.findFileForTenant(event.tenantId(), event.fileId());
    FileObjectDto dto = FileDtoAssembler.toDto(current);
    if (dto.virusScanStatus().isTerminal()) {
      return ProcessOutcome.IGNORED_ALREADY_FINAL;
    }
    try {
      storageService.completeUpload(event.tenantId(), event.fileId(), incoming.name(), current.version());
      return ProcessOutcome.APPLIED;
    } catch (BusinessException ex) {
      if ("OPTIMISTIC_LOCK_CONFLICT".equals(ex.error().code())) {
        return ProcessOutcome.IGNORED_VERSION_CONFLICT;
      }
      throw ex;
    }
  }
}
