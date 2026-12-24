package com.company.alop.invoice.domain.relation;

import java.time.Instant;
import java.util.Objects;

/** Immutable link between an original invoice and a red-flush or reissued invoice. */
public record InvoiceRelation(
    long id,
    long tenantId,
    long sourceInvoiceId,
    long targetInvoiceId,
    InvoiceRelationType relationType,
    Instant createdAt) {

  public InvoiceRelation {
    if (id <= 0 || tenantId <= 0 || sourceInvoiceId <= 0 || targetInvoiceId <= 0) {
      throw new IllegalArgumentException("ids and tenantId must be positive");
    }
    if (sourceInvoiceId == targetInvoiceId) {
      throw new IllegalArgumentException("sourceInvoiceId and targetInvoiceId must differ");
    }
    Objects.requireNonNull(relationType, "relationType");
    Objects.requireNonNull(createdAt, "createdAt");
  }
}
