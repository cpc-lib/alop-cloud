package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code invoice_red_flush_application} rows. */
public class RedFlushApplicationRowEntity {
  private Long id;
  private Long tenantId;
  private String applicationNo;
  private Long originalInvoiceId;
  private String reason;
  private BigDecimal requestedAmount;
  private String status;
  private String providerRequestNo;
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getApplicationNo() { return applicationNo; }
  public void setApplicationNo(String applicationNo) { this.applicationNo = applicationNo; }
  public Long getOriginalInvoiceId() { return originalInvoiceId; }
  public void setOriginalInvoiceId(Long originalInvoiceId) { this.originalInvoiceId = originalInvoiceId; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public BigDecimal getRequestedAmount() { return requestedAmount; }
  public void setRequestedAmount(BigDecimal requestedAmount) { this.requestedAmount = requestedAmount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getProviderRequestNo() { return providerRequestNo; }
  public void setProviderRequestNo(String providerRequestNo) { this.providerRequestNo = providerRequestNo; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
