package com.company.alop.invoice.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence row mapping for the {@code invoice_relation} table. */
public class InvoiceRelationEntity {
  private long id;
  private long tenantId;
  private long sourceInvoiceId;
  private long targetInvoiceId;
  private String relationType;
  private LocalDateTime createdAt;

  public long getId() { return id; }
  public void setId(long id) { this.id = id; }
  public long getTenantId() { return tenantId; }
  public void setTenantId(long tenantId) { this.tenantId = tenantId; }
  public long getSourceInvoiceId() { return sourceInvoiceId; }
  public void setSourceInvoiceId(long sourceInvoiceId) { this.sourceInvoiceId = sourceInvoiceId; }
  public long getTargetInvoiceId() { return targetInvoiceId; }
  public void setTargetInvoiceId(long targetInvoiceId) { this.targetInvoiceId = targetInvoiceId; }
  public String getRelationType() { return relationType; }
  public void setRelationType(String relationType) { this.relationType = relationType; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
