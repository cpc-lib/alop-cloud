package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Strongly-typed MyBatis projection for {@code billing_rule} rows. */
public class BillingRuleRowEntity {
  private Long id;
  private String chargeType;
  private LocalDate startDate;
  private LocalDate endDate;
  private BigDecimal unitPrice;
  private BigDecimal quantity;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getChargeType() { return chargeType; }
  public void setChargeType(String chargeType) { this.chargeType = chargeType; }
  public LocalDate getStartDate() { return startDate; }
  public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
  public LocalDate getEndDate() { return endDate; }
  public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
  public BigDecimal getUnitPrice() { return unitPrice; }
  public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
  public BigDecimal getQuantity() { return quantity; }
  public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
}
