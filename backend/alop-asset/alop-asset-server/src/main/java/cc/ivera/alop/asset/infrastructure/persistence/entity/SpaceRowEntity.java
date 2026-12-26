package cc.ivera.alop.asset.infrastructure.persistence.entity;

/** Strongly-typed persistence projection for {@code asset_space} rows. */
public class SpaceRowEntity {
  private Long id;
  private Long tenantId;
  private Long assetId;
  private Long parentSpaceId;
  private String spaceCode;
  private String spaceName;
  private String spaceType;
  private Integer levelNo;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getAssetId() { return assetId; }
  public void setAssetId(Long assetId) { this.assetId = assetId; }
  public Long getParentSpaceId() { return parentSpaceId; }
  public void setParentSpaceId(Long parentSpaceId) { this.parentSpaceId = parentSpaceId; }
  public String getSpaceCode() { return spaceCode; }
  public void setSpaceCode(String spaceCode) { this.spaceCode = spaceCode; }
  public String getSpaceName() { return spaceName; }
  public void setSpaceName(String spaceName) { this.spaceName = spaceName; }
  public String getSpaceType() { return spaceType; }
  public void setSpaceType(String spaceType) { this.spaceType = spaceType; }
  public Integer getLevelNo() { return levelNo; }
  public void setLevelNo(Integer levelNo) { this.levelNo = levelNo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
