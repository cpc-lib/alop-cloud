package cc.ivera.alop.iam.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code permission} rows. */
public class PermissionRowEntity {
  private Long id;
  private String permissionCode;
  private String permissionName;
  private String moduleCode;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getPermissionCode() { return permissionCode; }
  public void setPermissionCode(String permissionCode) { this.permissionCode = permissionCode; }
  public String getPermissionName() { return permissionName; }
  public void setPermissionName(String permissionName) { this.permissionName = permissionName; }
  public String getModuleCode() { return moduleCode; }
  public void setModuleCode(String moduleCode) { this.moduleCode = moduleCode; }
}
