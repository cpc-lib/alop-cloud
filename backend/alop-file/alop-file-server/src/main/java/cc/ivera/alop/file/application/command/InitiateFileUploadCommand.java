package cc.ivera.alop.file.application.command;

import cc.ivera.alop.file.domain.model.FileErrors;
import cc.ivera.alop.framework.common.error.BusinessException;

/** Command to reserve tenant quota and register metadata for a new file upload. */
public record InitiateFileUploadCommand(
    long tenantId,
    long userId,
    String bucket,
    String originalName,
    String contentType,
    long sizeBytes,
    String sha256) {

  public InitiateFileUploadCommand {
    if (tenantId <= 0 || userId <= 0 || originalName == null || originalName.isBlank() || sizeBytes <= 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    bucket = (bucket == null || bucket.isBlank()) ? "alop-default" : bucket.trim();
    originalName = originalName.trim();
    contentType = (contentType == null || contentType.isBlank()) ? "application/octet-stream" : contentType.trim();
    sha256 = (sha256 == null) ? "" : sha256.trim();
  }
}
