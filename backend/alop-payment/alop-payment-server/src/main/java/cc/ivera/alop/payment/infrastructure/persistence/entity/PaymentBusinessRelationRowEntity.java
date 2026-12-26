package cc.ivera.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code payment_business_relation}. */
public class PaymentBusinessRelationRowEntity {
  private String businessType;
  private Long businessId;
  private BigDecimal expectedAmount;

  public String getBusinessType() { return businessType; }
  public void setBusinessType(String businessType) { this.businessType = businessType; }
  public Long getBusinessId() { return businessId; }
  public void setBusinessId(Long businessId) { this.businessId = businessId; }
  public BigDecimal getExpectedAmount() { return expectedAmount; }
  public void setExpectedAmount(BigDecimal expectedAmount) { this.expectedAmount = expectedAmount; }
}
