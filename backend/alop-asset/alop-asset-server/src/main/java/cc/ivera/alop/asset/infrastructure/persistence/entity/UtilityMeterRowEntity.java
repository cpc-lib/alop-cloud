package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed persistence projection for {@code utility_meter} rows. */
public class UtilityMeterRowEntity {
  private Long id;
  private Long tenantId;
  private String meterNo;
  private String utilityType;
  private String unitCode;
  private String meterScope;
  private String readingMode;
  private BigDecimal multiplier;
  private String serialNo;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getMeterNo() { return meterNo; }
  public void setMeterNo(String meterNo) { this.meterNo = meterNo; }
  public String getUtilityType() { return utilityType; }
  public void setUtilityType(String utilityType) { this.utilityType = utilityType; }
  public String getUnitCode() { return unitCode; }
  public void setUnitCode(String unitCode) { this.unitCode = unitCode; }
  public String getMeterScope() { return meterScope; }
  public void setMeterScope(String meterScope) { this.meterScope = meterScope; }
  public String getReadingMode() { return readingMode; }
  public void setReadingMode(String readingMode) { this.readingMode = readingMode; }
  public BigDecimal getMultiplier() { return multiplier; }
  public void setMultiplier(BigDecimal multiplier) { this.multiplier = multiplier; }
  public String getSerialNo() { return serialNo; }
  public void setSerialNo(String serialNo) { this.serialNo = serialNo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
