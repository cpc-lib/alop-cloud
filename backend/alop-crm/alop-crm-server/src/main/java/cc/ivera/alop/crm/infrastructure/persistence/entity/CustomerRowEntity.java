package cc.ivera.alop.crm.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code customer} rows. */
public class CustomerRowEntity {
  private Long id;
  private Long tenantId;
  private String customerNo;
  private String customerType;
  private String customerName;
  private Long ownerUserId;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getCustomerNo() { return customerNo; }
  public void setCustomerNo(String customerNo) { this.customerNo = customerNo; }
  public String getCustomerType() { return customerType; }
  public void setCustomerType(String customerType) { this.customerType = customerType; }
  public String getCustomerName() { return customerName; }
  public void setCustomerName(String customerName) { this.customerName = customerName; }
  public Long getOwnerUserId() { return ownerUserId; }
  public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
