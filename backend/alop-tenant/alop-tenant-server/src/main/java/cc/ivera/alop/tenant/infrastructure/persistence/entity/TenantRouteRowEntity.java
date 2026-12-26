package cc.ivera.alop.tenant.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code tenant_route} rows. */
public class TenantRouteRowEntity {
  private String routeType;
  private String datasourceKey;
  private String schemaName;
  private String region;
  private String storageNamespace;
  private String searchNamespace;
  private String status;

  public String getRouteType() { return routeType; }
  public void setRouteType(String routeType) { this.routeType = routeType; }
  public String getDatasourceKey() { return datasourceKey; }
  public void setDatasourceKey(String datasourceKey) { this.datasourceKey = datasourceKey; }
  public String getSchemaName() { return schemaName; }
  public void setSchemaName(String schemaName) { this.schemaName = schemaName; }
  public String getRegion() { return region; }
  public void setRegion(String region) { this.region = region; }
  public String getStorageNamespace() { return storageNamespace; }
  public void setStorageNamespace(String storageNamespace) { this.storageNamespace = storageNamespace; }
  public String getSearchNamespace() { return searchNamespace; }
  public void setSearchNamespace(String searchNamespace) { this.searchNamespace = searchNamespace; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
