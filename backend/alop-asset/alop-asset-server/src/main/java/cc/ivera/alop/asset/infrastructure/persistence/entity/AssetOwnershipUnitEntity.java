package cc.ivera.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Strongly-typed MyBatis persistence entity for {@code asset_ownership_unit}. */
public class AssetOwnershipUnitEntity {
  private Long id;
  private Long tenantId;
  private Long assetId;
  private Long resourceUnitId;
  private String ownerRefType;
  private Long ownerRefId;
  private String ownerUnitName;
  private String ownerCreditCode;
  private BigDecimal ownershipRatio;
  private Integer isPrimary;
  private LocalDate effectiveFrom;
  private LocalDate effectiveTo;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public String getOwnerRefType() { return ownerRefType; }
  public void setOwnerRefType(String ownerRefType) { this.ownerRefType = ownerRefType; }
  public Long getOwnerRefId() { return ownerRefId; }
  public void setOwnerRefId(Long ownerRefId) { this.ownerRefId = ownerRefId; }
  public String getOwnerUnitName() { return ownerUnitName; }
  public void setOwnerUnitName(String ownerUnitName) { this.ownerUnitName = ownerUnitName; }
  public String getOwnerCreditCode() { return ownerCreditCode; }
  public void setOwnerCreditCode(String ownerCreditCode) { this.ownerCreditCode = ownerCreditCode; }
  public BigDecimal getOwnershipRatio() { return ownershipRatio; }
  public void setOwnershipRatio(BigDecimal ownershipRatio) { this.ownershipRatio = ownershipRatio; }
  public Integer getIsPrimary() { return isPrimary; }
  public void setIsPrimary(Integer isPrimary) { this.isPrimary = isPrimary; }
  public LocalDate getEffectiveFrom() { return effectiveFrom; }
  public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
  public LocalDate getEffectiveTo() { return effectiveTo; }
  public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
