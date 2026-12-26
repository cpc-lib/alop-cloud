package cc.ivera.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis persistence projection for {@code sale_commission_record}. */
public class SaleCommissionRecordEntity {
  private Long beneficiarySupplierId;
  private BigDecimal grossCommission;

  public Long getBeneficiarySupplierId() { return beneficiarySupplierId; }
  public void setBeneficiarySupplierId(Long beneficiarySupplierId) { this.beneficiarySupplierId = beneficiarySupplierId; }
  public BigDecimal getGrossCommission() { return grossCommission; }
  public void setGrossCommission(BigDecimal grossCommission) { this.grossCommission = grossCommission; }
}
