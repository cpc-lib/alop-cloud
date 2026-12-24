package com.company.alop.search.domain.reindex;

import com.company.alop.search.api.enums.ReindexJobStatus;
import com.company.alop.search.domain.model.SearchErrorCode;
import com.company.alop.search.domain.model.TenantIndexNamespace;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain aggregate governing the command-driven lifecycle of a versioned,
 * tenant-isolated search index rebuild job.
 *
 * <p>Valid transitions:
 * <ul>
 *   <li>{@code PENDING -> RUNNING} ({@link #start(Instant)})</li>
 *   <li>{@code RUNNING -> SWITCHING} ({@link #beginSwitch()})</li>
 *   <li>{@code SWITCHING -> COMPLETED} ({@link #complete(Instant)})</li>
 *   <li>{@code RUNNING | SWITCHING -> FAILED} ({@link #fail(String, Instant)})</li>
 *   <li>{@code PENDING | RUNNING -> CANCELLED} ({@link #cancel(String, Instant)})</li>
 * </ul>
 */
public final class ReindexJob {

  private final String jobId;
  private final long tenantId;
  private final TenantIndexNamespace targetNamespace;
  private final String docType;

  private ReindexJobStatus status;
  private long processedCount;
  private long rejectedStaleCount;
  private String errorMessage;
  private Instant startedAt;
  private Instant completedAt;
  private long version;

  public ReindexJob(String jobId, long tenantId, TenantIndexNamespace targetNamespace, String docType) {
    if (jobId == null || jobId.isBlank()) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_QUERY + ": jobId must not be blank");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_QUERY + ": tenantId must be positive");
    }
    Objects.requireNonNull(targetNamespace, "targetNamespace must not be null");
    if (!targetNamespace.belongsToTenant(tenantId)) {
      throw new IllegalStateException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": namespace " + targetNamespace.name()
              + " does not belong to tenant " + tenantId);
    }
    this.jobId = jobId.trim();
    this.tenantId = tenantId;
    this.targetNamespace = targetNamespace;
    this.docType = (docType == null || docType.isBlank()) ? null : docType.trim().toUpperCase(java.util.Locale.ROOT);
    this.status = ReindexJobStatus.PENDING;
    this.version = 0L;
  }

  public void start(Instant now) {
    requireStatus(ReindexJobStatus.PENDING, "start");
    this.status = ReindexJobStatus.RUNNING;
    this.startedAt = Objects.requireNonNull(now, "now must not be null");
    this.errorMessage = null;
    this.version++;
  }

  public void recordProcessed(long appliedCount, long staleRejectedCount) {
    if (this.status != ReindexJobStatus.RUNNING) {
      throw invalidTransition("recordProcessed");
    }
    if (appliedCount < 0 || staleRejectedCount < 0) {
      throw new IllegalArgumentException("counts must be non-negative");
    }
    this.processedCount += appliedCount;
    this.rejectedStaleCount += staleRejectedCount;
    this.version++;
  }

  public void beginSwitch() {
    requireStatus(ReindexJobStatus.RUNNING, "beginSwitch");
    this.status = ReindexJobStatus.SWITCHING;
    this.version++;
  }

  public void complete(Instant now) {
    requireStatus(ReindexJobStatus.SWITCHING, "complete");
    this.status = ReindexJobStatus.COMPLETED;
    this.completedAt = Objects.requireNonNull(now, "now must not be null");
    this.errorMessage = null;
    this.version++;
  }

  public void fail(String reason, Instant now) {
    if (this.status != ReindexJobStatus.RUNNING && this.status != ReindexJobStatus.SWITCHING) {
      throw invalidTransition("fail");
    }
    this.status = ReindexJobStatus.FAILED;
    this.errorMessage = reason == null ? "Reindex failed" : reason.trim();
    this.completedAt = Objects.requireNonNull(now, "now must not be null");
    this.version++;
  }

  public void cancel(String reason, Instant now) {
    if (this.status != ReindexJobStatus.PENDING && this.status != ReindexJobStatus.RUNNING) {
      throw invalidTransition("cancel");
    }
    this.status = ReindexJobStatus.CANCELLED;
    this.errorMessage = reason == null ? "Reindex cancelled" : reason.trim();
    this.completedAt = Objects.requireNonNull(now, "now must not be null");
    this.version++;
  }

  private void requireStatus(ReindexJobStatus expected, String command) {
    if (this.status != expected) {
      throw invalidTransition(command);
    }
  }

  private IllegalStateException invalidTransition(String command) {
    return new IllegalStateException(
        SearchErrorCode.INVALID_REINDEX_TRANSITION + ": cannot execute '" + command
            + "' while job " + jobId + " is in status " + status);
  }

  public String getJobId() {
    return jobId;
  }

  public long getTenantId() {
    return tenantId;
  }

  public TenantIndexNamespace getTargetNamespace() {
    return targetNamespace;
  }

  public String getDocType() {
    return docType;
  }

  public ReindexJobStatus getStatus() {
    return status;
  }

  public long getProcessedCount() {
    return processedCount;
  }

  public long getRejectedStaleCount() {
    return rejectedStaleCount;
  }

  public String getErrorMessage() {
    return errorMessage;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getCompletedAt() {
    return completedAt;
  }

  public long getVersion() {
    return version;
  }
}
