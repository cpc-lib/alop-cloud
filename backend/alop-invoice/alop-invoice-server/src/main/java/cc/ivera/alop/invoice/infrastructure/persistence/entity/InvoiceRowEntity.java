package cc.ivera.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code invoice} rows. */
public class InvoiceRowEntity {
  private Long id;
  private Long tenantId;
  private String invoiceNo;
  private Long applicationId;
  private String provider;
  private String providerInvoiceId;
  private String invoiceType;
  private String blueOrRed;
  private BigDecimal amount;
  private BigDecimal taxAmount;
  private String status;
  private LocalDateTime issuedAt;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
  private Long customerId;
  private String title;
  private String applicationNo;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getInvoiceNo() { return invoiceNo; }
  public void setInvoiceNo(String invoiceNo) { this.invoiceNo = invoiceNo; }
  public Long getApplicationId() { return applicationId; }
  public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }
  public String getProvider() { return provider; }
  public void setProvider(String provider) { this.provider = provider; }
  public String getProviderInvoiceId() { return providerInvoiceId; }
  public void setProviderInvoiceId(String providerInvoiceId) { this.providerInvoiceId = providerInvoiceId; }
  public String getInvoiceType() { return invoiceType; }
  public void setInvoiceType(String invoiceType) { this.invoiceType = invoiceType; }
  public String getBlueOrRed() { return blueOrRed; }
  public void setBlueOrRed(String blueOrRed) { this.blueOrRed = blueOrRed; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public BigDecimal getTaxAmount() { return taxAmount; }
  public void setTaxAmount(BigDecimal taxAmount) { this.taxAmount = taxAmount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getIssuedAt() { return issuedAt; }
  public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getTitle() { return title; }
  public void setTitle(String title) { this.title = title; }
  public String getApplicationNo() { return applicationNo; }
  public void setApplicationNo(String applicationNo) { this.applicationNo = applicationNo; }
}
