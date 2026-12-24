package com.company.alop.ownersettlement.infrastructure.integration;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Persistent-style IntegrationTask store tracking AP payable handoffs idempotently. */
public final class OwnerSettlementIntegrationTaskStore {

  public enum TaskStatus { PENDING, SUCCEEDED, FAILED }

  public record TaskEntry(
      String idempotencyKey,
      long tenantId,
      long statementId,
      String taskType,
      TaskStatus status,
      Long externalRefId,
      Instant updatedAt) {}

  private final Map<String, TaskEntry> tasks = new ConcurrentHashMap<>();

  public Optional<TaskEntry> findByKey(String idempotencyKey) {
    return Optional.ofNullable(tasks.get(idempotencyKey));
  }

  public TaskEntry recordPending(String idempotencyKey, long tenantId, long statementId, String taskType, Instant now) {
    return tasks.computeIfAbsent(
        idempotencyKey,
        k -> new TaskEntry(k, tenantId, statementId, taskType, TaskStatus.PENDING, null, now));
  }

  public TaskEntry markSucceeded(String idempotencyKey, long externalRefId, Instant now) {
    return tasks.compute(idempotencyKey, (k, existing) -> {
      if (existing == null) {
        throw new IllegalStateException("Integration task not found: " + k);
      }
      return new TaskEntry(
          existing.idempotencyKey(), existing.tenantId(), existing.statementId(),
          existing.taskType(), TaskStatus.SUCCEEDED, externalRefId, now);
    });
  }

  public TaskEntry markFailed(String idempotencyKey, Instant now) {
    return tasks.compute(idempotencyKey, (k, existing) -> {
      if (existing == null) {
        throw new IllegalStateException("Integration task not found: " + k);
      }
      return new TaskEntry(
          existing.idempotencyKey(), existing.tenantId(), existing.statementId(),
          existing.taskType(), TaskStatus.FAILED, existing.externalRefId(), now);
    });
  }
}
