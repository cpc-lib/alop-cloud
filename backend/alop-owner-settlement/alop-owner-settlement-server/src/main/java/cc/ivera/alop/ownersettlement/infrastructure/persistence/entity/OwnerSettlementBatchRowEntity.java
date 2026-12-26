package cc.ivera.alop.ownersettlement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code owner_settlement_batch} (and owner statement view) rows. */
public class OwnerSettlementBatchRowEntity {
  private Long id;
  private Long tenantId;
  private String batchNo;
  private Long ownerId;
  private LocalDate periodStart;
  private LocalDate periodEnd;
  private BigDecimal grossEligibleAmount;
  private BigDecimal deductionAmount;
  private BigDecimal payableAmount;
  private String currency;
  private String status;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
  private String statementMetaJson;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getBatchNo() { return batchNo; }
  public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
  public Long getOwnerId() { return ownerId; }
  public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
  public LocalDate getPeriodStart() { return periodStart; }
  public void setPeriodStart(LocalDate periodStart) { this.periodStart = periodStart; }
  public LocalDate getPeriodEnd() { return periodEnd; }
  public void setPeriodEnd(LocalDate periodEnd) { this.periodEnd = periodEnd; }
  public BigDecimal getGrossEligibleAmount() { return grossEligibleAmount; }
  public void setGrossEligibleAmount(BigDecimal grossEligibleAmount) { this.grossEligibleAmount = grossEligibleAmount; }
  public BigDecimal getDeductionAmount() { return deductionAmount; }
  public void setDeductionAmount(BigDecimal deductionAmount) { this.deductionAmount = deductionAmount; }
  public BigDecimal getPayableAmount() { return payableAmount; }
  public void setPayableAmount(BigDecimal payableAmount) { this.payableAmount = payableAmount; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
  public String getStatementMetaJson() { return statementMetaJson; }
  public void setStatementMetaJson(String statementMetaJson) { this.statementMetaJson = statementMetaJson; }
}
