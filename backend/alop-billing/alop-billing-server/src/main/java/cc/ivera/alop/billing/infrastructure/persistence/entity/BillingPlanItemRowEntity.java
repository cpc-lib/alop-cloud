package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for due {@code billing_plan_item} joined with {@code billing_plan}. */
public class BillingPlanItemRowEntity {
  private Long tenantId;
  private Long agreementId;
  private Long id;
  private Long sourceRuleId;
  private String chargeType;
  private LocalDateTime periodStart;
  private LocalDateTime periodEnd;
  private LocalDate dueDate;
  private BigDecimal plannedAmount;
  private String calculationTrace;

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getSourceRuleId() { return sourceRuleId; }
  public void setSourceRuleId(Long sourceRuleId) { this.sourceRuleId = sourceRuleId; }
  public String getChargeType() { return chargeType; }
  public void setChargeType(String chargeType) { this.chargeType = chargeType; }
  public LocalDateTime getPeriodStart() { return periodStart; }
  public void setPeriodStart(LocalDateTime periodStart) { this.periodStart = periodStart; }
  public LocalDateTime getPeriodEnd() { return periodEnd; }
  public void setPeriodEnd(LocalDateTime periodEnd) { this.periodEnd = periodEnd; }
  public LocalDate getDueDate() { return dueDate; }
  public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
  public BigDecimal getPlannedAmount() { return plannedAmount; }
  public void setPlannedAmount(BigDecimal plannedAmount) { this.plannedAmount = plannedAmount; }
  public String getCalculationTrace() { return calculationTrace; }
  public void setCalculationTrace(String calculationTrace) { this.calculationTrace = calculationTrace; }
}
