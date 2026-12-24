package com.company.alop.file.application.command;

import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;

/** Command to bind an available (virus-scan-clean) file to a business entity. */
public record BindFileCommand(
    long tenantId,
    long userId,
    long fileId,
    String businessType,
    long businessId,
    String tag) {

  public BindFileCommand {
    if (tenantId <= 0 || userId <= 0 || fileId <= 0 || businessId <= 0
        || businessType == null || businessType.isBlank()) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    businessType = businessType.trim();
    tag = (tag == null || tag.isBlank()) ? "ATTACHMENT" : tag.trim();
  }
}
