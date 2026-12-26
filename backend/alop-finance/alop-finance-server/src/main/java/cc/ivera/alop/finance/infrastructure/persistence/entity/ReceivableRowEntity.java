package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code receivable} rows. */
public class ReceivableRowEntity {
  private Long id;
  private Long tenantId;
  private String receivableNo;
  private Long customerId;
  private Long agreementId;
  private Long billId;
  private String chargeType;
  private LocalDate dueDate;
  private BigDecimal originalAmount;
  private BigDecimal adjustmentAmount;
  private BigDecimal receivableAmount;
  private BigDecimal allocatedAmount;
  private BigDecimal outstandingAmount;
  private String status;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getReceivableNo() { return receivableNo; }
  public void setReceivableNo(String receivableNo) { this.receivableNo = receivableNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getBillId() { return billId; }
  public void setBillId(Long billId) { this.billId = billId; }
  public String getChargeType() { return chargeType; }
  public void setChargeType(String chargeType) { this.chargeType = chargeType; }
  public LocalDate getDueDate() { return dueDate; }
  public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
  public BigDecimal getOriginalAmount() { return originalAmount; }
  public void setOriginalAmount(BigDecimal originalAmount) { this.originalAmount = originalAmount; }
  public BigDecimal getAdjustmentAmount() { return adjustmentAmount; }
  public void setAdjustmentAmount(BigDecimal adjustmentAmount) { this.adjustmentAmount = adjustmentAmount; }
  public BigDecimal getReceivableAmount() { return receivableAmount; }
  public void setReceivableAmount(BigDecimal receivableAmount) { this.receivableAmount = receivableAmount; }
  public BigDecimal getAllocatedAmount() { return allocatedAmount; }
  public void setAllocatedAmount(BigDecimal allocatedAmount) { this.allocatedAmount = allocatedAmount; }
  public BigDecimal getOutstandingAmount() { return outstandingAmount; }
  public void setOutstandingAmount(BigDecimal outstandingAmount) { this.outstandingAmount = outstandingAmount; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
