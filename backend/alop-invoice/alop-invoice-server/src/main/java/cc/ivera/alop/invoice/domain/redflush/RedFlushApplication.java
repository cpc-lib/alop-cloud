package cc.ivera.alop.invoice.domain.redflush;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.invoice.domain.model.InvoiceErrors;
import java.time.Instant;
import java.util.Objects;

/**
 * Red-flush application aggregate root.
 * Uncertainty ({@code UNKNOWN}) must be resolved by provider query, never by blind retry.
 */
public final class RedFlushApplication {

  private final long id;
  private final long tenantId;
  private final long originalInvoiceId;
  private final String reason;
  private final Instant requestedAt;
  private RedFlushStatus status;
  private String providerRequestNo;
  private Long redInvoiceId;
  private String redInvoiceNo;
  private int version;
  private transient RedFlushStatus persistedStatus;

  private RedFlushApplication(
      long id,
      long tenantId,
      long originalInvoiceId,
      String reason,
      Instant requestedAt,
      RedFlushStatus status,
      String providerRequestNo,
      Long redInvoiceId,
      String redInvoiceNo,
      int version) {
    if (id <= 0 || tenantId <= 0 || originalInvoiceId <= 0) {
      throw new IllegalArgumentException("id, tenantId and originalInvoiceId must be positive");
    }
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.originalInvoiceId = originalInvoiceId;
    this.reason = reason.trim();
    this.requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
    this.status = Objects.requireNonNull(status, "status");
    this.providerRequestNo = providerRequestNo;
    this.redInvoiceId = redInvoiceId;
    this.redInvoiceNo = redInvoiceNo;
    this.version = version;
  }

  public static RedFlushApplication draft(
      long id, long tenantId, long originalInvoiceId, String reason, Instant requestedAt) {
    return new RedFlushApplication(
        id, tenantId, originalInvoiceId, reason, requestedAt,
        RedFlushStatus.DRAFT, null, null, null, 0);
  }

  public static RedFlushApplication reconstitute(
      long id,
      long tenantId,
      long originalInvoiceId,
      String reason,
      Instant requestedAt,
      RedFlushStatus status,
      String providerRequestNo,
      Long redInvoiceId,
      String redInvoiceNo,
      int version) {
    RedFlushApplication app = new RedFlushApplication(
        id, tenantId, originalInvoiceId, reason, requestedAt,
        status, providerRequestNo, redInvoiceId, redInvoiceNo, version);
    app.persistedStatus = status;
    return app;
  }

  public RedFlushStatus persistedStatus() { return persistedStatus; }
  public void markPersisted(RedFlushStatus persistedStatus) { this.persistedStatus = persistedStatus; }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long originalInvoiceId() { return originalInvoiceId; }
  public String reason() { return reason; }
  public Instant requestedAt() { return requestedAt; }
  public RedFlushStatus status() { return status; }
  public String providerRequestNo() { return providerRequestNo; }
  public Long redInvoiceId() { return redInvoiceId; }
  public String redInvoiceNo() { return redInvoiceNo; }
  public int version() { return version; }

  public void submit() {
    move(RedFlushStatus.DRAFT, RedFlushStatus.SUBMITTED);
  }

  public void approve() {
    move(RedFlushStatus.SUBMITTED, RedFlushStatus.APPROVED);
  }

  public void startProcessing(String providerRequestNo) {
    if (providerRequestNo == null || providerRequestNo.isBlank()) {
      throw new BusinessException(InvoiceErrors.PROVIDER_RESULT_REQUIRED);
    }
    move(RedFlushStatus.APPROVED, RedFlushStatus.PROCESSING);
    this.providerRequestNo = providerRequestNo.trim();
  }

  public void markSucceeded(long redInvoiceId, String redInvoiceNo) {
    if (redInvoiceId <= 0 || redInvoiceNo == null || redInvoiceNo.isBlank()) {
      throw new BusinessException(InvoiceErrors.PROVIDER_RESULT_REQUIRED);
    }
    move(RedFlushStatus.PROCESSING, RedFlushStatus.SUCCEEDED);
    this.redInvoiceId = redInvoiceId;
    this.redInvoiceNo = redInvoiceNo.trim();
  }

  public void markFailed() {
    move(RedFlushStatus.PROCESSING, RedFlushStatus.FAILED);
  }

  public void markUnknown() {
    move(RedFlushStatus.PROCESSING, RedFlushStatus.UNKNOWN);
  }

  public void resolveUnknownSucceeded(long redInvoiceId, String redInvoiceNo) {
    if (redInvoiceId <= 0 || redInvoiceNo == null || redInvoiceNo.isBlank()) {
      throw new BusinessException(InvoiceErrors.PROVIDER_RESULT_REQUIRED);
    }
    move(RedFlushStatus.UNKNOWN, RedFlushStatus.SUCCEEDED);
    this.redInvoiceId = redInvoiceId;
    this.redInvoiceNo = redInvoiceNo.trim();
  }

  public void resolveUnknownFailed() {
    move(RedFlushStatus.UNKNOWN, RedFlushStatus.FAILED);
  }

  public void resolveUnknownRejected() {
    move(RedFlushStatus.UNKNOWN, RedFlushStatus.REJECTED);
  }

  private void move(RedFlushStatus expected, RedFlushStatus target) {
    if (status != expected) {
      throw new BusinessException(InvoiceErrors.INVALID_STATE);
    }
    status = target;
    version++;
  }
}
