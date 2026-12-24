package com.company.alop.asset.infrastructure.integration;

import java.time.Instant;
import java.util.Objects;

/**
 * Persistent-ready representation of a retryable, idempotent cross-domain integration task (SPEC Section 13).
 */
public record AssetIntegrationTask(
    long id,
    long tenantId,
    String idempotencyKey,
    AssetIntegrationTaskType taskType,
    String payload,
    AssetIntegrationTaskStatus status,
    int attempts,
    String lastError,
    Instant createdAt,
    Instant updatedAt) {

  public AssetIntegrationTask {
    if (id <= 0 || tenantId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new IllegalArgumentException("idempotencyKey must not be blank");
    }
    Objects.requireNonNull(taskType, "taskType must not be null");
    if (payload == null || payload.isBlank()) {
      throw new IllegalArgumentException("payload must not be blank");
    }
    Objects.requireNonNull(status, "status must not be null");
    if (attempts < 0) {
      throw new IllegalArgumentException("attempts must not be negative");
    }
    Objects.requireNonNull(createdAt, "createdAt must not be null");
    Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public AssetIntegrationTask markProcessing(Instant now) {
    if (status != AssetIntegrationTaskStatus.PENDING && status != AssetIntegrationTaskStatus.FAILED) {
      throw new IllegalStateException("INVALID_INTEGRATION_TASK_TRANSITION");
    }
    return new AssetIntegrationTask(
        id, tenantId, idempotencyKey, taskType, payload,
        AssetIntegrationTaskStatus.PROCESSING, attempts + 1, lastError, createdAt,
        Objects.requireNonNull(now, "now must not be null"));
  }

  public AssetIntegrationTask markCompleted(Instant now) {
    if (status != AssetIntegrationTaskStatus.PROCESSING) {
      throw new IllegalStateException("INVALID_INTEGRATION_TASK_TRANSITION");
    }
    return new AssetIntegrationTask(
        id, tenantId, idempotencyKey, taskType, payload,
        AssetIntegrationTaskStatus.COMPLETED, attempts, null, createdAt,
        Objects.requireNonNull(now, "now must not be null"));
  }

  public AssetIntegrationTask markFailed(String error, Instant now) {
    if (status != AssetIntegrationTaskStatus.PROCESSING) {
      throw new IllegalStateException("INVALID_INTEGRATION_TASK_TRANSITION");
    }
    return new AssetIntegrationTask(
        id, tenantId, idempotencyKey, taskType, payload,
        AssetIntegrationTaskStatus.FAILED, attempts, error, createdAt,
        Objects.requireNonNull(now, "now must not be null"));
  }
}
