package cc.ivera.alop.operations.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code operation_work_order} rows. */
public class WorkOrderRowEntity {
  private Long id;
  private String workOrderNo;
  private String workOrderType;
  private Long resourceUnitId;
  private String priority;
  private String status;
  private LocalDateTime slaDueAt;
  private String description;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getWorkOrderNo() { return workOrderNo; }
  public void setWorkOrderNo(String workOrderNo) { this.workOrderNo = workOrderNo; }
  public String getWorkOrderType() { return workOrderType; }
  public void setWorkOrderType(String workOrderType) { this.workOrderType = workOrderType; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public String getPriority() { return priority; }
  public void setPriority(String priority) { this.priority = priority; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getSlaDueAt() { return slaDueAt; }
  public void setSlaDueAt(LocalDateTime slaDueAt) { this.slaDueAt = slaDueAt; }
  public String getDescription() { return description; }
  public void setDescription(String description) { this.description = description; }
}
