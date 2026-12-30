package cc.ivera.alop.integration.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code export_task}. */
public class ExportTaskRowEntity {
  private Long id;
  private Long tenantId;
  private String taskNo;
  private String exportType;
  private String status;
  private Long fileId;
  private Long createdBy;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getTaskNo() { return taskNo; }
  public void setTaskNo(String taskNo) { this.taskNo = taskNo; }
  public String getExportType() { return exportType; }
  public void setExportType(String exportType) { this.exportType = exportType; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getFileId() { return fileId; }
  public void setFileId(Long fileId) { this.fileId = fileId; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
}
