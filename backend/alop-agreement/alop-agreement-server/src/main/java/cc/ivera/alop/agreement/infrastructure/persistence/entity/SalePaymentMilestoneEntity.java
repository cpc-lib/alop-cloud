package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

public class SalePaymentMilestoneEntity {
  private Long id;
  private Long tenantId;
  private Long contractId;
  private Integer milestoneSeq;
  private String milestoneType;
  private LocalDate dueDate;
  private BigDecimal plannedAmount;
  private BigDecimal paidAmount;
  private Integer escrowRequired;
  private Long escrowAccountId;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getContractId() { return contractId; }
  public void setContractId(Long contractId) { this.contractId = contractId; }
  public Integer getMilestoneSeq() { return milestoneSeq; }
  public void setMilestoneSeq(Integer milestoneSeq) { this.milestoneSeq = milestoneSeq; }
  public String getMilestoneType() { return milestoneType; }
  public void setMilestoneType(String milestoneType) { this.milestoneType = milestoneType; }
  public LocalDate getDueDate() { return dueDate; }
  public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
  public BigDecimal getPlannedAmount() { return plannedAmount; }
  public void setPlannedAmount(BigDecimal plannedAmount) { this.plannedAmount = plannedAmount; }
  public BigDecimal getPaidAmount() { return paidAmount; }
  public void setPaidAmount(BigDecimal paidAmount) { this.paidAmount = paidAmount; }
  public Integer getEscrowRequired() { return escrowRequired; }
  public void setEscrowRequired(Integer escrowRequired) { this.escrowRequired = escrowRequired; }
  public Long getEscrowAccountId() { return escrowAccountId; }
  public void setEscrowAccountId(Long escrowAccountId) { this.escrowAccountId = escrowAccountId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
