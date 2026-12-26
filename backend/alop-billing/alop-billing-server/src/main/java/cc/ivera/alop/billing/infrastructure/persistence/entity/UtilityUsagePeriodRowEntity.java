package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code utility_usage_period} rows. */
public class UtilityUsagePeriodRowEntity {
  private Long meterId;
  private String utilityType;
  private BigDecimal billableUsage;
  private Long tariffPlanId;
  private String status;

  public Long getMeterId() { return meterId; }
  public void setMeterId(Long meterId) { this.meterId = meterId; }
  public String getUtilityType() { return utilityType; }
  public void setUtilityType(String utilityType) { this.utilityType = utilityType; }
  public BigDecimal getBillableUsage() { return billableUsage; }
  public void setBillableUsage(BigDecimal billableUsage) { this.billableUsage = billableUsage; }
  public Long getTariffPlanId() { return tariffPlanId; }
  public void setTariffPlanId(Long tariffPlanId) { this.tariffPlanId = tariffPlanId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
