package cc.ivera.alop.crm.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code opportunity} rows. */
public class OpportunityRowEntity {
  private Long id;
  private Long tenantId;
  private String opportunityNo;
  private Long customerId;
  private String opportunityType;
  private Long ownerUserId;
  private String stage;
  private String lostReasonCode;
  private String lostReason;
  private Integer version;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getOpportunityNo() { return opportunityNo; }
  public void setOpportunityNo(String opportunityNo) { this.opportunityNo = opportunityNo; }
  public Long getCustomerId() { return customerId; }
  public void setCustomerId(Long customerId) { this.customerId = customerId; }
  public String getOpportunityType() { return opportunityType; }
  public void setOpportunityType(String opportunityType) { this.opportunityType = opportunityType; }
  public Long getOwnerUserId() { return ownerUserId; }
  public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
  public String getStage() { return stage; }
  public void setStage(String stage) { this.stage = stage; }
  public String getLostReasonCode() { return lostReasonCode; }
  public void setLostReasonCode(String lostReasonCode) { this.lostReasonCode = lostReasonCode; }
  public String getLostReason() { return lostReason; }
  public void setLostReason(String lostReason) { this.lostReason = lostReason; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
