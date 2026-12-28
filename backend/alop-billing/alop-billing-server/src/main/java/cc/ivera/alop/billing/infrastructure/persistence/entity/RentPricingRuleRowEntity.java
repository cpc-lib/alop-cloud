package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code rent_pricing_rule} rows. */
public class RentPricingRuleRowEntity {
  private Long id;
  private Long tenantId;
  private String ruleCode;
  private String ruleName;
  private String chargeMode;
  private BigDecimal unitPrice;
  private String currency;
  private String paymentCycle;
  private Integer freeRentDays;
  private BigDecimal escalationRatePct;
  private Integer escalationIntervalMonths;
  private BigDecimal lateFeeDailyRatePct;
  private Integer graceDays;
  private String roundingMode;
  private String status;
  private LocalDate effectiveFrom;
  private LocalDate effectiveTo;
  private String remark;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getRuleCode() { return ruleCode; }
  public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
  public String getRuleName() { return ruleName; }
  public void setRuleName(String ruleName) { this.ruleName = ruleName; }
  public String getChargeMode() { return chargeMode; }
  public void setChargeMode(String chargeMode) { this.chargeMode = chargeMode; }
  public BigDecimal getUnitPrice() { return unitPrice; }
  public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getPaymentCycle() { return paymentCycle; }
  public void setPaymentCycle(String paymentCycle) { this.paymentCycle = paymentCycle; }
  public Integer getFreeRentDays() { return freeRentDays; }
  public void setFreeRentDays(Integer freeRentDays) { this.freeRentDays = freeRentDays; }
  public BigDecimal getEscalationRatePct() { return escalationRatePct; }
  public void setEscalationRatePct(BigDecimal escalationRatePct) { this.escalationRatePct = escalationRatePct; }
  public Integer getEscalationIntervalMonths() { return escalationIntervalMonths; }
  public void setEscalationIntervalMonths(Integer escalationIntervalMonths) { this.escalationIntervalMonths = escalationIntervalMonths; }
  public BigDecimal getLateFeeDailyRatePct() { return lateFeeDailyRatePct; }
  public void setLateFeeDailyRatePct(BigDecimal lateFeeDailyRatePct) { this.lateFeeDailyRatePct = lateFeeDailyRatePct; }
  public Integer getGraceDays() { return graceDays; }
  public void setGraceDays(Integer graceDays) { this.graceDays = graceDays; }
  public String getRoundingMode() { return roundingMode; }
  public void setRoundingMode(String roundingMode) { this.roundingMode = roundingMode; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDate getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDate getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
  public String getRemark() { return remark; }
  public void setRemark(String remark) { this.remark = remark; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
