package cc.ivera.alop.ownersettlement.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code owner_settlement_item} rows. */
public class OwnerSettlementItemRowEntity {
  private Long id;
  private Long tenantId;
  private Long batchId;
  private String sourceType;
  private Long sourceId;
  private BigDecimal grossAmount;
  private BigDecimal deductionAmount;
  private BigDecimal settlementAmount;
  private String calculationTraceJson;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getBatchId() { return batchId; }
  public void setBatchId(Long batchId) { this.batchId = batchId; }
  public String getSourceType() { return sourceType; }
  public void setSourceType(String sourceType) { this.sourceType = sourceType; }
  public Long getSourceId() { return sourceId; }
  public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
  public BigDecimal getGrossAmount() { return grossAmount; }
  public void setGrossAmount(BigDecimal grossAmount) { this.grossAmount = grossAmount; }
  public BigDecimal getDeductionAmount() { return deductionAmount; }
  public void setDeductionAmount(BigDecimal deductionAmount) { this.deductionAmount = deductionAmount; }
  public BigDecimal getSettlementAmount() { return settlementAmount; }
  public void setSettlementAmount(BigDecimal settlementAmount) { this.settlementAmount = settlementAmount; }
  public String getCalculationTraceJson() { return calculationTraceJson; }
  public void setCalculationTraceJson(String calculationTraceJson) { this.calculationTraceJson = calculationTraceJson; }
}
