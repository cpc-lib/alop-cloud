package cc.ivera.alop.agreement.infrastructure.persistence.entity;

/** Strongly-typed MyBatis persistence projection for {@code sale_online_filing}. */
public class SaleOnlineFilingEntity {
  private Long id;
  private Long tenantId;
  private Long contractId;
  private String filingRequestNo;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getContractId() { return contractId; }
  public void setContractId(Long contractId) { this.contractId = contractId; }
  public String getFilingRequestNo() { return filingRequestNo; }
  public void setFilingRequestNo(String filingRequestNo) { this.filingRequestNo = filingRequestNo; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
