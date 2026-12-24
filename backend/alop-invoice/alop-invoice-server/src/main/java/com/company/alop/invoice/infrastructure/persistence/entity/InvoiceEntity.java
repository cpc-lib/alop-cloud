package com.company.alop.invoice.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Persistence row mapping for the {@code invoice} table. */
public class InvoiceEntity {
  private long id;
  private long tenantId;
  private String invoiceNo;
  private long applicationId;
  private String provider;
  private String invoiceType;
  private String status;
  private BigDecimal amount;
  private BigDecimal taxAmount;
  private String providerInvoiceNo;
  private Long pdfFileId;
  private Long ofdFileId;
  private LocalDateTime issuedAt;
  private LocalDateTime updatedAt;
  private int version;

  public long getId() { return id; }
  public void setId(long id) { this.id = id; }
  public long getTenantId() { return tenantId; }
  public void setTenantId(long tenantId) { this.tenantId = tenantId; }
  public String getInvoiceNo() { return invoiceNo; }
  public void setInvoiceNo(String invoiceNo) { this.invoiceNo = invoiceNo; }
  public long getApplicationId() { return applicationId; }
  public void setApplicationId(long applicationId) { this.applicationId = applicationId; }
  public String getProvider() { return provider; }
  public void setProvider(String provider) { this.provider = provider; }
  public String getInvoiceType() { return invoiceType; }
  public void setInvoiceType(String invoiceType) { this.invoiceType = invoiceType; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public BigDecimal getTaxAmount() { return taxAmount; }
  public void setTaxAmount(BigDecimal taxAmount) { this.taxAmount = taxAmount; }
  public String getProviderInvoiceNo() { return providerInvoiceNo; }
  public void setProviderInvoiceNo(String providerInvoiceNo) { this.providerInvoiceNo = providerInvoiceNo; }
  public Long getPdfFileId() { return pdfFileId; }
  public void setPdfFileId(Long pdfFileId) { this.pdfFileId = pdfFileId; }
  public Long getOfdFileId() { return ofdFileId; }
  public void setOfdFileId(Long ofdFileId) { this.ofdFileId = ofdFileId; }
  public LocalDateTime getIssuedAt() { return issuedAt; }
  public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
  public int getVersion() { return version; }
  public void setVersion(int version) { this.version = version; }
}
