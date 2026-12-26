package cc.ivera.alop.infra.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code system_dict}. */
public class SystemDictRowEntity {
  private Long id;
  private Long tenantId;
  private String dictType;
  private String itemCode;
  private String itemLabel;
  private Integer sortOrder;
  private String status;

  public SystemDictRowEntity() {
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getDictType() { return dictType; }
  public void setDictType(String dictType) { this.dictType = dictType; }
  public String getItemCode() { return itemCode; }
  public void setItemCode(String itemCode) { this.itemCode = itemCode; }
  public String getItemLabel() { return itemLabel; }
  public void setItemLabel(String itemLabel) { this.itemLabel = itemLabel; }
  public Integer getSortOrder() { return sortOrder; }
  public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
