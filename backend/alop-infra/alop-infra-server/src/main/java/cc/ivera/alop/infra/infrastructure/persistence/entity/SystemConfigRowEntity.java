package cc.ivera.alop.infra.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code system_config}. */
public class SystemConfigRowEntity {
  private Long id;
  private Long tenantId;
  private String configKey;
  private String configValue;
  private String valueType;
  private String status;
  private Integer version;

  public SystemConfigRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getConfigKey() { return configKey; }
  public void setConfigKey(String configKey) { this.configKey = configKey; }
  public String getConfigValue() { return configValue; }
  public void setConfigValue(String configValue) { this.configValue = configValue; }
  public String getValueType() { return valueType; }
  public void setValueType(String valueType) { this.valueType = valueType; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
}
