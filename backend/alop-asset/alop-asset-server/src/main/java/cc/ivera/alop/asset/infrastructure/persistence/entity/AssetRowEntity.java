package cc.ivera.alop.asset.infrastructure.persistence.entity;

/** Strongly-typed persistence projection for {@code asset} rows. */
public class AssetRowEntity {
  private Long id;
  private Long tenantId;
  private String assetCode;
  private String assetName;
  private String assetType;
  private String ownershipType;
  private String operationMode;
  private String status;
  private Long managementTeamId;
  private Integer version;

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
  public String getOwnershipType() { return ownershipType; }
  public void setOwnershipType(String ownershipType) { this.ownershipType = ownershipType; }
  public String getOperationMode() { return operationMode; }
  public void setOperationMode(String operationMode) { this.operationMode = operationMode; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getManagementTeamId() { return managementTeamId; }
  public void setManagementTeamId(Long managementTeamId) { this.managementTeamId = managementTeamId; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
