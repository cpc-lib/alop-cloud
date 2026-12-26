package cc.ivera.alop.tax.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code tax_rule} rows. */
public class TaxRuleRowEntity {
  private Long id;
  private Long tenantId;
  private String jurisdictionCode;
  private String taxCategoryCode;
  private String taxMode;
  private BigDecimal taxRate;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;
  private Integer versionNo;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getJurisdictionCode() { return jurisdictionCode; }
  public void setJurisdictionCode(String jurisdictionCode) { this.jurisdictionCode = jurisdictionCode; }
  public String getTaxCategoryCode() { return taxCategoryCode; }
  public void setTaxCategoryCode(String taxCategoryCode) { this.taxCategoryCode = taxCategoryCode; }
  public String getTaxMode() { return taxMode; }
  public void setTaxMode(String taxMode) { this.taxMode = taxMode; }
  public BigDecimal getTaxRate() { return taxRate; }
  public void setTaxRate(BigDecimal taxRate) { this.taxRate = taxRate; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
  public Integer getVersionNo() { return versionNo; }
  public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
