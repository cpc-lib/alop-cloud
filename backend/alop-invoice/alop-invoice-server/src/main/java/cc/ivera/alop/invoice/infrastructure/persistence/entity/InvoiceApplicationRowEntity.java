package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code invoice_application} rows. */
public class InvoiceApplicationRowEntity {
  private Long id;
  private Long tenantId;
  private String applicationNo;
  private Long customerId;
  private String invoiceType;
  private String title;
  private BigDecimal requestedAmount;
  private String deliveryMode;
  private String status;
  private String providerRequestNo;
  private LocalDateTime submittedAt;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getApplicationNo() { return applicationNo; }
  public void setApplicationNo(String applicationNo) { this.applicationNo = applicationNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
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
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
