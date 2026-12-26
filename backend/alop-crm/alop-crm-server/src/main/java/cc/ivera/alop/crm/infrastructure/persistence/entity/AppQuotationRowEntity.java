package cc.ivera.alop.crm.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for joined {@code quotation} + {@code quotation_version} rows. */
public class AppQuotationRowEntity {
  private Long id;
  private String quotationNo;
  private Long customerId;
  private Long opportunityId;
  private Integer currentVersionNo;
  private String status;
  private Long versionId;
  private String currency;
  private LocalDateTime validFrom;
  private LocalDateTime validUntil;
  private BigDecimal totalAmount;
  private BigDecimal depositAmount;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getQuotationNo() { return quotationNo; }
  public void setQuotationNo(String quotationNo) { this.quotationNo = quotationNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getOpportunityId() { return opportunityId; }
  public void setOpportunityId(Long opportunityId) { this.opportunityId = opportunityId; }
  public Integer getCurrentVersionNo() { return currentVersionNo; }
  public void setCurrentVersionNo(Integer currentVersionNo) { this.currentVersionNo = currentVersionNo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getVersionId() { return versionId; }
  public void setVersionId(Long versionId) { this.versionId = versionId; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public LocalDateTime getValidFrom() { return validFrom; }
  public void setValidFrom(LocalDateTime validFrom) { this.validFrom = validFrom; }
  public LocalDateTime getValidUntil() { return validUntil; }
  public void setValidUntil(LocalDateTime validUntil) { this.validUntil = validUntil; }
  public BigDecimal getTotalAmount() { return totalAmount; }
  public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
  public BigDecimal getDepositAmount() { return depositAmount; }
  public void setDepositAmount(BigDecimal depositAmount) { this.depositAmount = depositAmount; }
}
