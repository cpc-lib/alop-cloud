package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code utility_tariff_tier} rows. */
public class UtilityTariffTierRowEntity {
  private Long tariffPlanId;
  private Integer tierNo;
  private BigDecimal thresholdFrom;
  private BigDecimal thresholdTo;
  private String timeBucket;
  private BigDecimal unitPrice;

  public Long getTariffPlanId() { return tariffPlanId; }
  public void setTariffPlanId(Long tariffPlanId) { this.tariffPlanId = tariffPlanId; }
  public Integer getTierNo() { return tierNo; }
  public void setTierNo(Integer tierNo) { this.tierNo = tierNo; }
  public BigDecimal getThresholdFrom() { return thresholdFrom; }
  public void setThresholdFrom(BigDecimal thresholdFrom) { this.thresholdFrom = thresholdFrom; }
  public BigDecimal getThresholdTo() { return thresholdTo; }
  public void setThresholdTo(BigDecimal thresholdTo) { this.thresholdTo = thresholdTo; }
  public String getTimeBucket() { return timeBucket; }
  public void setTimeBucket(String timeBucket) { this.timeBucket = timeBucket; }
  public BigDecimal getUnitPrice() { return unitPrice; }
  public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
}
