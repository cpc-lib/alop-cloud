package com.company.alop.invoice.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence row mapping for the {@code invoice_delivery_instruction} table. */
public class DeliveryInstructionEntity {
  private long id;
  private long tenantId;
  private long invoiceId;
  private long applicationId;
  private String deliveryType;
  private String source;
  private Long parentInstructionId;
  private String templateCode;
  private String subjectSnapshot;
  private String recipientSetHash;
  private String status;
  private long requestedBy;
  private LocalDateTime requestedAt;
  private LocalDateTime sentAt;
  private int version;

  public long getId() { return id; }
  public void setId(long id) { this.id = id; }
  public long getTenantId() { return tenantId; }
  public void setTenantId(long tenantId) { this.tenantId = tenantId; }
  public long getInvoiceId() { return invoiceId; }
  public void setInvoiceId(long invoiceId) { this.invoiceId = invoiceId; }
  public long getApplicationId() { return applicationId; }
  public void setApplicationId(long applicationId) { this.applicationId = applicationId; }
  public String getDeliveryType() { return deliveryType; }
  public void setDeliveryType(String deliveryType) { this.deliveryType = deliveryType; }
  public String getSource() { return source; }
  public void setSource(String source) { this.source = source; }
  public Long getParentInstructionId() { return parentInstructionId; }
  public void setParentInstructionId(Long parentInstructionId) { this.parentInstructionId = parentInstructionId; }
  public String getTemplateCode() { return templateCode; }
  public void setTemplateCode(String templateCode) { this.templateCode = templateCode; }
  public String getSubjectSnapshot() { return subjectSnapshot; }
  public void setSubjectSnapshot(String subjectSnapshot) { this.subjectSnapshot = subjectSnapshot; }
  public String getRecipientSetHash() { return recipientSetHash; }
  public void setRecipientSetHash(String recipientSetHash) { this.recipientSetHash = recipientSetHash; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public long getRequestedBy() { return requestedBy; }
  public void setRequestedBy(long requestedBy) { this.requestedBy = requestedBy; }
  public LocalDateTime getRequestedAt() { return requestedAt; }
  public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }
  public LocalDateTime getSentAt() { return sentAt; }
  public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }
  public int getVersion() { return version; }
  public void setVersion(int version) { this.version = version; }
}
