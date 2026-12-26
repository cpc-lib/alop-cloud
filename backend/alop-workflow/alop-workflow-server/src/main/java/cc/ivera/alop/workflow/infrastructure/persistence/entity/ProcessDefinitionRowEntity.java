package cc.ivera.alop.workflow.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code workflow_process_definition}. */
public class ProcessDefinitionRowEntity {
  private Long id;
  private Long tenantId;
  private String processKey;
  private Integer version;
  private String displayName;
  private String bpmnResourcePath;
  private String allowedBusinessTypesJson;
  private Boolean active;

  public ProcessDefinitionRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getProcessKey() { return processKey; }
  public void setProcessKey(String processKey) { this.processKey = processKey; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public String getDisplayName() { return displayName; }
  public void setDisplayName(String displayName) { this.displayName = displayName; }
  public String getBpmnResourcePath() { return bpmnResourcePath; }
  public void setBpmnResourcePath(String bpmnResourcePath) { this.bpmnResourcePath = bpmnResourcePath; }
  public String getAllowedBusinessTypesJson() { return allowedBusinessTypesJson; }
  public void setAllowedBusinessTypesJson(String allowedBusinessTypesJson) { this.allowedBusinessTypesJson = allowedBusinessTypesJson; }
  public Boolean getActive() { return active; }
  public void setActive(Boolean active) { this.active = active; }
}
