package cc.ivera.alop.agreement.infrastructure.persistence.entity;

/** Strongly-typed MyBatis persistence projection for {@code sale_mortgage_application}. */
public class SaleMortgageApplicationEntity {
  private Long id;
  private Long tenantId;
  private String mortgageNo;
  private String providerRef;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getMortgageNo() { return mortgageNo; }
  public void setMortgageNo(String mortgageNo) { this.mortgageNo = mortgageNo; }
  public String getProviderRef() { return providerRef; }
  public void setProviderRef(String providerRef) { this.providerRef = providerRef; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
