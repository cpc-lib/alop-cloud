package cc.ivera.alop.asset.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for DataScope-filtered {@code asset} rows. */
public class AssetScopeRowEntity {
  private Long id;
  private Long tenantId;
  private String assetCode;
  private String assetName;
  private String assetType;
  private String cityCode;
  private String status;
  private Long orgId;
  private Long managementTeamId;
  private Long createdBy;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getAssetCode() { return assetCode; }
  public void setAssetCode(String assetCode) { this.assetCode = assetCode; }
  public String getAssetName() { return assetName; }
  public void setAssetName(String assetName) { this.assetName = assetName; }
  public String getAssetType() { return assetType; }
  public void setAssetType(String assetType) { this.assetType = assetType; }
  public String getCityCode() { return cityCode; }
  public void setCityCode(String cityCode) { this.cityCode = cityCode; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getOrgId() { return orgId; }
  public void setOrgId(Long orgId) { this.orgId = orgId; }
  public Long getManagementTeamId() { return managementTeamId; }
  public void setManagementTeamId(Long managementTeamId) { this.managementTeamId = managementTeamId; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
}
