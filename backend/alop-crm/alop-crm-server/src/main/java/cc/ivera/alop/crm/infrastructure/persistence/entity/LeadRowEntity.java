package cc.ivera.alop.crm.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code crm_lead} rows. */
public class LeadRowEntity {
  private Long id;
  private Long tenantId;
  private String leadNo;
  private String source;
  private String name;
  private Long ownerUserId;
  private String status;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getLeadNo() { return leadNo; }
  public void setLeadNo(String leadNo) { this.leadNo = leadNo; }
  public String getSource() { return source; }
  public void setSource(String source) { this.source = source; }
  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public Long getOwnerUserId() { return ownerUserId; }
  public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
