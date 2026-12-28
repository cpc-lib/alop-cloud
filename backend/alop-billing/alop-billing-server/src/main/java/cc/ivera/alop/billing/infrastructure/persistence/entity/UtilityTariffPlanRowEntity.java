package cc.ivera.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code utility_tariff_plan} joined with {@code utility_tariff_policy_ext}. */
public class UtilityTariffPlanRowEntity {
  private Long id;
  private Long tenantId;
  private String tariffCode;
  private String tariffName;
  private String utilityType;
  private String pricingMode;
  private String currency;
  private String unitCode;
  private Integer versionNo;
  private LocalDateTime effectiveFrom;
  private LocalDateTime effectiveTo;
  private String status;
  private BigDecimal meterMultiplierDefault;
  private BigDecimal lossFactorPct;
  private String allocationMethod;
  private BigDecimal minChargeAmount;
  private String peakHoursDesc;
  private String remark;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getTariffCode() { return tariffCode; }
  public void setTariffCode(String tariffCode) { this.tariffCode = tariffCode; }
  public String getTariffName() { return tariffName; }
  public void setTariffName(String tariffName) { this.tariffName = tariffName; }
  public String getUtilityType() { return utilityType; }
  public void setUtilityType(String utilityType) { this.utilityType = utilityType; }
  public String getPricingMode() { return pricingMode; }
  public void setPricingMode(String pricingMode) { this.pricingMode = pricingMode; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getUnitCode() { return unitCode; }
  public void setUnitCode(String unitCode) { this.unitCode = unitCode; }
  public Integer getVersionNo() { return versionNo; }
  public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
  public LocalDateTime getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDateTime getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public BigDecimal getMeterMultiplierDefault() { return meterMultiplierDefault; }
  public void setMeterMultiplierDefault(BigDecimal meterMultiplierDefault) { this.meterMultiplierDefault = meterMultiplierDefault; }
  public BigDecimal getLossFactorPct() { return lossFactorPct; }
  public void setLossFactorPct(BigDecimal lossFactorPct) { this.lossFactorPct = lossFactorPct; }
  public String getAllocationMethod() { return allocationMethod; }
  public void setAllocationMethod(String allocationMethod) { this.allocationMethod = allocationMethod; }
  public BigDecimal getMinChargeAmount() { return minChargeAmount; }
  public void setMinChargeAmount(BigDecimal minChargeAmount) { this.minChargeAmount = minChargeAmount; }
  public String getPeakHoursDesc() { return peakHoursDesc; }
  public void setPeakHoursDesc(String peakHoursDesc) { this.peakHoursDesc = peakHoursDesc; }
  public String getRemark() { return remark; }
  public void setRemark(String remark) { this.remark = remark; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
