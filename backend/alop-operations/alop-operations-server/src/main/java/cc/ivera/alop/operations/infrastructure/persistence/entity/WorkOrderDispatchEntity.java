package cc.ivera.alop.operations.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Strongly-typed MyBatis persistence entity for {@code work_order_dispatch}.
 */
public class WorkOrderDispatchEntity {

  private Long id;
  private Long tenantId;
  private Long workOrderId;
  private String dispatchMode;
  private String assigneeType;
  private Long assigneeId;
  private Long supplierId;
  private String status;
  private LocalDateTime respondDeadlineAt;
  private LocalDateTime acceptedAt;
  private LocalDateTime arrivedAt;
  private LocalDateTime completedAt;
  private BigDecimal checkinLat;
  private BigDecimal checkinLng;
  private String beforeFileIds;
  private String afterFileIds;
  private Integer warrantyDays;
  private Integer version;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }

  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }

  public Long getWorkOrderId() { return workOrderId; }
  public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }

  public String getDispatchMode() { return dispatchMode; }
  public void setDispatchMode(String dispatchMode) { this.dispatchMode = dispatchMode; }

  public String getAssigneeType() { return assigneeType; }
  public void setAssigneeType(String assigneeType) { this.assigneeType = assigneeType; }

  public Long getAssigneeId() { return assigneeId; }
  public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }

  public Long getSupplierId() { return supplierId; }
  public void setSupplierId(Long supplierId) { this.supplierId = supplierId; }

  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }

  public LocalDateTime getRespondDeadlineAt() { return respondDeadlineAt; }
  public void setRespondDeadlineAt(LocalDateTime respondDeadlineAt) { this.respondDeadlineAt = respondDeadlineAt; }

  public LocalDateTime getAcceptedAt() { return acceptedAt; }
  public void setAcceptedAt(LocalDateTime acceptedAt) { this.acceptedAt = acceptedAt; }

  public LocalDateTime getArrivedAt() { return arrivedAt; }
  public void setArrivedAt(LocalDateTime arrivedAt) { this.arrivedAt = arrivedAt; }

  public LocalDateTime getCompletedAt() { return completedAt; }
  public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }

  public BigDecimal getCheckinLat() { return checkinLat; }
  public void setCheckinLat(BigDecimal checkinLat) { this.checkinLat = checkinLat; }

  public BigDecimal getCheckinLng() { return checkinLng; }
  public void setCheckinLng(BigDecimal checkinLng) { this.checkinLng = checkinLng; }

  public String getBeforeFileIds() { return beforeFileIds; }
  public void setBeforeFileIds(String beforeFileIds) { this.beforeFileIds = beforeFileIds; }

  public String getAfterFileIds() { return afterFileIds; }
  public void setAfterFileIds(String afterFileIds) { this.afterFileIds = afterFileIds; }

  public Integer getWarrantyDays() { return warrantyDays; }
  public void setWarrantyDays(Integer warrantyDays) { this.warrantyDays = warrantyDays; }

  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }

  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
