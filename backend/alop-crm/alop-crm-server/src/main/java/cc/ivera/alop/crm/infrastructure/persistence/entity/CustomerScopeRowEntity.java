package cc.ivera.alop.crm.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for DataScope-filtered {@code customer} rows. */
public class CustomerScopeRowEntity {
  private Long id;
  private String customerNo;
  private String customerType;
  private String customerName;
  private String status;
  private Long orgId;
  private Long ownerTeamId;
  private Long ownerUserId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getCustomerNo() { return customerNo; }
  public void setCustomerNo(String customerNo) { this.customerNo = customerNo; }
  public String getCustomerType() { return customerType; }
  public void setCustomerType(String customerType) { this.customerType = customerType; }
  public String getCustomerName() { return customerName; }
  public void setCustomerName(String customerName) { this.customerName = customerName; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getOrgId() { return orgId; }
  public void setOrgId(Long orgId) { this.orgId = orgId; }
  public Long getOwnerTeamId() { return ownerTeamId; }
  public void setOwnerTeamId(Long ownerTeamId) { this.ownerTeamId = ownerTeamId; }
  public Long getOwnerUserId() { return ownerUserId; }
  public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
}
