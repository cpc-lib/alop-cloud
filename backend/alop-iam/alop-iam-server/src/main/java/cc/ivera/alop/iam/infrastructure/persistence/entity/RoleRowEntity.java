package cc.ivera.alop.iam.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code role} rows. */
public class RoleRowEntity {
  private Long id;
  private Long tenantId;
  private String roleCode;
  private String roleName;
  private String status;
  private Integer riskLevel;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getRoleCode() { return roleCode; }
  public void setRoleCode(String roleCode) { this.roleCode = roleCode; }
  public String getRoleName() { return roleName; }
  public void setRoleName(String roleName) { this.roleName = roleName; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getRiskLevel() { return riskLevel; }
  public void setRiskLevel(Integer riskLevel) { this.riskLevel = riskLevel; }
}
