package cc.ivera.alop.tenant.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code tenant} rows. */
public class TenantRowEntity {
  private Long id;
  private String tenantCreateRequestId;
  private String tenantCode;
  private String tenantName;
  private String tenantType;
  private String status;
  private Long packageId;
  private String timezone;
  private String currency;
  private Long version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getTenantCreateRequestId() { return tenantCreateRequestId; }
  public void setTenantCreateRequestId(String tenantCreateRequestId) { this.tenantCreateRequestId = tenantCreateRequestId; }
  public String getTenantCode() { return tenantCode; }
  public void setTenantCode(String tenantCode) { this.tenantCode = tenantCode; }
  public String getTenantName() { return tenantName; }
  public void setTenantName(String tenantName) { this.tenantName = tenantName; }
  public String getTenantType() { return tenantType; }
  public void setTenantType(String tenantType) { this.tenantType = tenantType; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getPackageId() { return packageId; }
  public void setPackageId(Long packageId) { this.packageId = packageId; }
  public String getTimezone() { return timezone; }
  public void setTimezone(String timezone) { this.timezone = timezone; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public Long getVersion() { return version; }
  public void setVersion(Long version) { this.version = version; }
}
