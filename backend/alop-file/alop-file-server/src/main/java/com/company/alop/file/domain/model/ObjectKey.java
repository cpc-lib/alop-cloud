package com.company.alop.file.domain.model;

import com.company.alop.framework.common.error.BusinessException;
import java.util.Objects;

/**
 * Value object guaranteeing every stored object key is strictly namespaced under its tenant prefix
 * ({@code t-{tenantId}/uploads/{fileId}/{sanitizedName}}) with no path traversal segments.
 */
public record ObjectKey(String value) {

  public ObjectKey {
    if (value == null || value.isBlank()) {
      throw new BusinessException(FileErrors.INVALID_OBJECT_KEY);
    }
    String normalized = value.trim();
    if (normalized.startsWith("/") || normalized.contains("\\") || normalized.contains("..")
        || normalized.contains("//")) {
      throw new BusinessException(FileErrors.INVALID_OBJECT_KEY);
    }
    value = normalized;
  }

  public static String tenantPrefix(long tenantId) {
    if (tenantId <= 0) {
      throw new BusinessException(FileErrors.INVALID_OBJECT_KEY);
    }
    return "t-" + tenantId + "/";
  }

  public static ObjectKey forUpload(long tenantId, long fileId, String originalName) {
    if (tenantId <= 0 || fileId <= 0 || originalName == null || originalName.isBlank()) {
      throw new BusinessException(FileErrors.INVALID_OBJECT_KEY);
    }
    String safeName = sanitizeFilename(originalName);
    return new ObjectKey("t-" + tenantId + "/uploads/" + fileId + "/" + safeName);
  }

  public static String sanitizeFilename(String rawName) {
    Objects.requireNonNull(rawName, "originalName must not be null");
    String trimmed = rawName.trim();
    String leaf = trimmed.replace('\\', '/');
    int lastSlash = leaf.lastIndexOf('/');
    if (lastSlash >= 0) {
      leaf = leaf.substring(lastSlash + 1);
    }
    String sanitized = leaf.replaceAll("[^a-zA-Z0-9._-]", "_");
    if (sanitized.isBlank() || ".".equals(sanitized) || "..".equals(sanitized)) {
      return "file.bin";
    }
    return sanitized;
  }

  public boolean belongsToTenant(long tenantId) {
    return tenantId > 0 && value.startsWith(tenantPrefix(tenantId));
  }

  public void assertBelongsToTenant(long tenantId) {
    if (!belongsToTenant(tenantId)) {
      throw new BusinessException(FileErrors.FILE_TENANT_MISMATCH);
    }
  }
}
