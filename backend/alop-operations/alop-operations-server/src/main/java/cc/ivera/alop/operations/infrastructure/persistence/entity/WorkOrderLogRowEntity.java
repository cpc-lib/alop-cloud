package cc.ivera.alop.operations.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code operation_work_order_log} rows. */
public class WorkOrderLogRowEntity {
  private Long id;
  private Long workOrderId;
  private String action;
  private String fromStatus;
  private String toStatus;
  private Long operatorId;
  private String remark;
  private LocalDateTime occurredAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getWorkOrderId() { return workOrderId; }
  public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }
  public String getAction() { return action; }
  public void setAction(String action) { this.action = action; }
  public String getFromStatus() { return fromStatus; }
  public void setFromStatus(String fromStatus) { this.fromStatus = fromStatus; }
  public String getToStatus() { return toStatus; }
  public void setToStatus(String toStatus) { this.toStatus = toStatus; }
  public Long getOperatorId() { return operatorId; }
  public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
  public String getRemark() { return remark; }
  public void setRemark(String remark) { this.remark = remark; }
  public LocalDateTime getOccurredAt() { return occurredAt; }
  public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
}
