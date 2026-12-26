package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis persistence projection for {@code sale_subscription_item}. */
public class SaleSubscriptionItemEntity {
  private Long resourceUnitId;
  private BigDecimal estimatedArea;
  private BigDecimal agreedAmount;

  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public BigDecimal getEstimatedArea() { return estimatedArea; }
  public void setEstimatedArea(BigDecimal estimatedArea) { this.estimatedArea = estimatedArea; }
  public BigDecimal getAgreedAmount() { return agreedAmount; }
  public void setAgreedAmount(BigDecimal agreedAmount) { this.agreedAmount = agreedAmount; }
}
