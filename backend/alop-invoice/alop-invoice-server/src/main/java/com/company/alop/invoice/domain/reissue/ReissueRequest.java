package com.company.alop.invoice.domain.reissue;

import java.time.Instant;
import java.util.Objects;

/**
 * Value object enforcing the V7.0 rule that reissuing an invoice always requires a new application.
 */
public record ReissueRequest(
    long tenantId,
    long originalInvoiceId,
    long redInvoiceId,
    String newApplicationNo,
    String reason,
    long requestedBy,
    Instant requestedAt) {

  public ReissueRequest {
    if (tenantId <= 0 || originalInvoiceId <= 0 || redInvoiceId <= 0 || requestedBy <= 0) {
      throw new IllegalArgumentException("ids must be positive");
    }
    if (originalInvoiceId == redInvoiceId) {
      throw new IllegalArgumentException("originalInvoiceId and redInvoiceId must differ");
    }
    if (newApplicationNo == null || newApplicationNo.isBlank()) {
      throw new IllegalArgumentException("newApplicationNo must not be blank (reissue requires new application)");
    }
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    newApplicationNo = newApplicationNo.trim();
    reason = reason.trim();
    Objects.requireNonNull(requestedAt, "requestedAt");
  }
}
