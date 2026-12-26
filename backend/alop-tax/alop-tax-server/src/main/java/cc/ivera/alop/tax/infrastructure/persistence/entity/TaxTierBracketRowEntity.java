package cc.ivera.alop.tax.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code tax_tier_bracket} rows. */
public class TaxTierBracketRowEntity {
  private BigDecimal taxRate;
  private Integer versionNo;

  public BigDecimal getTaxRate() { return taxRate; }
  public void setTaxRate(BigDecimal taxRate) { this.taxRate = taxRate; }
  public Integer getVersionNo() { return versionNo; }
  public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
}
