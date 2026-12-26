package cc.ivera.alop.organization.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code organization_unit} rows. */
public class OrganizationUnitRowEntity {
  private Long id;
  private Long tenantId;
  private Long parentId;
  private String orgCode;
  private String orgName;
  private String orgType;
  private String path;
  private Integer levelNo;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getParentId() { return parentId; }
  public void setParentId(Long parentId) { this.parentId = parentId; }
  public String getOrgCode() { return orgCode; }
  public void setOrgCode(String orgCode) { this.orgCode = orgCode; }
  public String getOrgName() { return orgName; }
  public void setOrgName(String orgName) { this.orgName = orgName; }
  public String getOrgType() { return orgType; }
  public void setOrgType(String orgType) { this.orgType = orgType; }
  public String getPath() { return path; }
  public void setPath(String path) { this.path = path; }
  public Integer getLevelNo() { return levelNo; }
  public void setLevelNo(Integer levelNo) { this.levelNo = levelNo; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
