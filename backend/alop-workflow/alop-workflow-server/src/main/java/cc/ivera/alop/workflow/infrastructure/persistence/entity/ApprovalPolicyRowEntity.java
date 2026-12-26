package cc.ivera.alop.workflow.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code workflow_approval_policy}. */
public class ApprovalPolicyRowEntity {
  private Long id;
  private Long tenantId;
  private String processKey;
  private Integer version;
  private Boolean active;
  private String rulesJson;

  public ApprovalPolicyRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getProcessKey() { return processKey; }
  public void setProcessKey(String processKey) { this.processKey = processKey; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public Boolean getActive() { return active; }
  public void setActive(Boolean active) { this.active = active; }
  public String getRulesJson() { return rulesJson; }
  public void setRulesJson(String rulesJson) { this.rulesJson = rulesJson; }
}
