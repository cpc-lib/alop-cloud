package com.company.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Persistence row mapping for the {@code invoice_application} table. */
public class InvoiceApplicationEntity {
  private long id;
  private long tenantId;
  private String applicationNo;
  private long customerId;
  private String invoiceType;
  private String title;
  private BigDecimal requestedAmount;
  private String deliveryMode;
  private String status;
  private String providerRequestNo;
  private LocalDateTime submittedAt;
  private int version;

  public long getId() { return id; }
  public void setId(long id) { this.id = id; }
  public long getTenantId() { return tenantId; }
  public void setTenantId(long tenantId) { this.tenantId = tenantId; }
  public String getApplicationNo() { return applicationNo; }
  public void setApplicationNo(String applicationNo) { this.applicationNo = applicationNo; }
  public long getCustomerId() { return customerId; }
  public void setCustomerId(long customerId) { this.customerId = customerId; }
  public String getInvoiceType() { return invoiceType; }
  public void setInvoiceType(String invoiceType) { this.invoiceType = invoiceType; }
  public String getTitle() { return title; }
  public void setTitle(String title) { this.title = title; }
  public BigDecimal getRequestedAmount() { return requestedAmount; }
  public void setRequestedAmount(BigDecimal requestedAmount) { this.requestedAmount = requestedAmount; }
  public String getDeliveryMode() { return deliveryMode; }
  public void setDeliveryMode(String deliveryMode) { this.deliveryMode = deliveryMode; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getProviderRequestNo() { return providerRequestNo; }
  public void setProviderRequestNo(String providerRequestNo) { this.providerRequestNo = providerRequestNo; }
  public LocalDateTime getSubmittedAt() { return submittedAt; }
  public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
  public int getVersion() { return version; }
  public void setVersion(int version) { this.version = version; }
}
