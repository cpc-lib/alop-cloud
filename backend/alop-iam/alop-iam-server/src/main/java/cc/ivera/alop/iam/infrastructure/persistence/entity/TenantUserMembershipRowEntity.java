package cc.ivera.alop.iam.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code tenant_user_membership} rows. */
public class TenantUserMembershipRowEntity {
  private Long id;
  private Long tenantId;
  private Long userId;
  private String displayName;
  private String status;
  private Long primaryOrgId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getUserId() { return userId; }
  public void setUserId(Long userId) { this.userId = userId; }
  public String getDisplayName() { return displayName; }
  public void setDisplayName(String displayName) { this.displayName = displayName; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getPrimaryOrgId() { return primaryOrgId; }
  public void setPrimaryOrgId(Long primaryOrgId) { this.primaryOrgId = primaryOrgId; }
}
