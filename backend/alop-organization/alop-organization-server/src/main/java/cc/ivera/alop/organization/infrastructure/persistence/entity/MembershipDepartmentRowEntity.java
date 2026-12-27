package cc.ivera.alop.organization.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis row entity for membership_department_rel (zero untyped Map). */
public class MembershipDepartmentRowEntity {

  private Long id;
  private Long tenantId;
  private Long membershipId;
  private Long orgId;
  private Boolean isPrimary;
  private String title;
  private String status;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

  public Long getMembershipId() { return membershipId; }
  public void setMembershipId(Long membershipId) { this.membershipId = membershipId; }

  public Long getOrgId() { return orgId; }
  public void setOrgId(Long orgId) { this.orgId = orgId; }

  public Boolean getIsPrimary() { return isPrimary; }
  public void setIsPrimary(Boolean isPrimary) { this.isPrimary = isPrimary; }

  public String getTitle() { return title; }
  public void setTitle(String title) { this.title = title; }

  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }

  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
