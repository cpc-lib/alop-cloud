package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code invoice_delivery_instruction} rows (with optional joined invoice fields). */
public class DeliveryInstructionRowEntity {
  private Long id;
  private Long tenantId;
  private Long invoiceId;
  private Long applicationId;
  private String deliveryType;
  private String source;
  private String templateCode;
  private String recipientSetHash;
  private String status;
  private LocalDateTime requestedAt;
  private LocalDateTime sentAt;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
  private String invoiceNo;
  private Long pdfFileId;
  private Long ofdFileId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getInvoiceId() { return invoiceId; }
  public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
  public Long getApplicationId() { return applicationId; }
  public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }
  public String getDeliveryType() { return deliveryType; }
  public void setDeliveryType(String deliveryType) { this.deliveryType = deliveryType; }
  public String getSource() { return source; }
  public void setSource(String source) { this.source = source; }
  public String getTemplateCode() { return templateCode; }
  public void setTemplateCode(String templateCode) { this.templateCode = templateCode; }
  public String getRecipientSetHash() { return recipientSetHash; }
  public void setRecipientSetHash(String recipientSetHash) { this.recipientSetHash = recipientSetHash; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getRequestedAt() { return requestedAt; }
  public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }
  public LocalDateTime getSentAt() { return sentAt; }
  public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
  public String getInvoiceNo() { return invoiceNo; }
  public void setInvoiceNo(String invoiceNo) { this.invoiceNo = invoiceNo; }
  public Long getPdfFileId() { return pdfFileId; }
  public void setPdfFileId(Long pdfFileId) { this.pdfFileId = pdfFileId; }
  public Long getOfdFileId() { return ofdFileId; }
  public void setOfdFileId(Long ofdFileId) { this.ofdFileId = ofdFileId; }
}
