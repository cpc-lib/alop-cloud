package com.company.alop.file.application.command;

import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.util.Objects;

/** Command to apply a virus scan result to a pending file using optimistic CAS version. */
public record CompleteFileUploadCommand(
    long tenantId,
    long fileId,
    VirusScanStatus scanStatus,
    int expectedVersion,
    String detail) {

  public CompleteFileUploadCommand {
    if (tenantId <= 0 || fileId <= 0 || expectedVersion < 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    scanStatus = Objects.requireNonNull(scanStatus, "scanStatus must not be null");
    detail = detail == null ? "" : detail.trim();
  }
}
