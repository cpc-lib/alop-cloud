package cc.ivera.alop.integration.infrastructure.persistence.entity;

/** MyBatis persistence row entity for {@code import_task}. */
public class ImportTaskRowEntity {
  private Long id;
  private Long tenantId;
  private String taskNo;
  private String importType;
  private Long sourceFileId;
  private String status;
  private Long totalRows;
  private Long successRows;
  private Long failedRows;
  private Long createdBy;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getTaskNo() { return taskNo; }
  public void setTaskNo(String taskNo) { this.taskNo = taskNo; }
  public String getImportType() { return importType; }
  public void setImportType(String importType) { this.importType = importType; }
  public Long getSourceFileId() { return sourceFileId; }
  public void setSourceFileId(Long sourceFileId) { this.sourceFileId = sourceFileId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getTotalRows() { return totalRows; }
  public void setTotalRows(Long totalRows) { this.totalRows = totalRows; }
  public Long getSuccessRows() { return successRows; }
  public void setSuccessRows(Long successRows) { this.successRows = successRows; }
  public Long getFailedRows() { return failedRows; }
  public void setFailedRows(Long failedRows) { this.failedRows = failedRows; }
  public Long getCreatedBy() { return createdBy; }
  public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
}
