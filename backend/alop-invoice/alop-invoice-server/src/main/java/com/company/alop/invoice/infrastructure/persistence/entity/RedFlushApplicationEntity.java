package com.company.alop.invoice.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence row mapping for the {@code invoice_red_flush_application} table. */
public class RedFlushApplicationEntity {
  private long id;
  private long tenantId;
  private long originalInvoiceId;
  private String reason;
  private LocalDateTime requestedAt;
  private String status;
  private String providerRequestNo;
  private Long redInvoiceId;
  private String redInvoiceNo;
  private int version;

  public long getId() { return id; }
  public void setId(long id) { this.id = id; }
  public long getTenantId() { return tenantId; }
  public void setTenantId(long tenantId) { this.tenantId = tenantId; }
  public long getOriginalInvoiceId() { return originalInvoiceId; }
  public void setOriginalInvoiceId(long originalInvoiceId) { this.originalInvoiceId = originalInvoiceId; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public LocalDateTime getRequestedAt() { return requestedAt; }
  public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getProviderRequestNo() { return providerRequestNo; }
  public void setProviderRequestNo(String providerRequestNo) { this.providerRequestNo = providerRequestNo; }
  public Long getRedInvoiceId() { return redInvoiceId; }
  public void setRedInvoiceId(Long redInvoiceId) { this.redInvoiceId = redInvoiceId; }
  public String getRedInvoiceNo() { return redInvoiceNo; }
  public void setRedInvoiceNo(String redInvoiceNo) { this.redInvoiceNo = redInvoiceNo; }
  public int getVersion() { return version; }
  public void setVersion(int version) { this.version = version; }
}
