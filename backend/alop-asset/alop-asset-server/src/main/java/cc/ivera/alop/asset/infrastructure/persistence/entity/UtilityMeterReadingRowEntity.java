package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed persistence projection for {@code utility_meter_reading} rows. */
public class UtilityMeterReadingRowEntity {
  private Long id;
  private Long tenantId;
  private Long meterId;
  private String readingNo;
  private LocalDateTime periodStart;
  private LocalDateTime periodEnd;
  private BigDecimal previousReading;
  private BigDecimal currentReading;
  private BigDecimal consumption;
  private String sourceType;
  private Integer versionNo;
  private Long supersedesReadingId;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getMeterId() { return meterId; }
  public void setMeterId(Long meterId) { this.meterId = meterId; }
  public String getReadingNo() { return readingNo; }
  public void setReadingNo(String readingNo) { this.readingNo = readingNo; }
  public LocalDateTime getPeriodStart() { return periodStart; }
  public void setPeriodStart(LocalDateTime periodStart) { this.periodStart = periodStart; }
  public LocalDateTime getPeriodEnd() { return periodEnd; }
  public void setPeriodEnd(LocalDateTime periodEnd) { this.periodEnd = periodEnd; }
  public BigDecimal getPreviousReading() { return previousReading; }
  public void setPreviousReading(BigDecimal previousReading) { this.previousReading = previousReading; }
  public BigDecimal getCurrentReading() { return currentReading; }
  public void setCurrentReading(BigDecimal currentReading) { this.currentReading = currentReading; }
  public BigDecimal getConsumption() { return consumption; }
  public void setConsumption(BigDecimal consumption) { this.consumption = consumption; }
  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }
  public Integer getVersionNo() { return versionNo; }
  public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
  public Long getSupersedesReadingId() { return supersedesReadingId; }
  public void setSupersedesReadingId(Long supersedesReadingId) { this.supersedesReadingId = supersedesReadingId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
