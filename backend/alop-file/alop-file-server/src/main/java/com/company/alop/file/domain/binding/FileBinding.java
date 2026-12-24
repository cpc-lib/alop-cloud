package com.company.alop.file.domain.binding;

import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Domain record linking an available file object to a business aggregate inside the same tenant. */
public record FileBinding(
    long id,
    long tenantId,
    long fileId,
    String businessType,
    long businessId,
    String tag,
    long boundBy,
    Instant createdAt) {

  public static final String DEFAULT_TAG = "ATTACHMENT";

  public FileBinding {
    if (id <= 0 || tenantId <= 0 || fileId <= 0 || businessId <= 0 || boundBy <= 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    if (businessType == null || businessType.isBlank()) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    businessType = businessType.trim();
    tag = (tag == null || tag.isBlank()) ? DEFAULT_TAG : tag.trim();
    createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
  }
}
