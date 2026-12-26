package cc.ivera.alop.iam.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for joined {@code tenant_user_membership} + {@code platform_user} views. */
public class TenantUserViewRowEntity {
  private Long userId;
  private Long membershipId;
  private String username;
  private String displayName;
  private String status;
  private Long primaryOrgId;
  private Integer version;

  public Long getUserId() { return userId; }
  public void setUserId(Long userId) { this.userId = userId; }
  public Long getMembershipId() { return membershipId; }
  public void setMembershipId(Long membershipId) { this.membershipId = membershipId; }
  public String getUsername() { return username; }
  public void setUsername(String username) { this.username = username; }
  public String getDisplayName() { return displayName; }
  public void setDisplayName(String displayName) { this.displayName = displayName; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getPrimaryOrgId() { return primaryOrgId; }
  public void setPrimaryOrgId(Long primaryOrgId) { this.primaryOrgId = primaryOrgId; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
