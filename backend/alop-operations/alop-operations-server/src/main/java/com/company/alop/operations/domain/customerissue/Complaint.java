package com.company.alop.operations.domain.customerissue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.ComplaintStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.time.Instant;
import java.util.Objects;

/** Complaint aggregate root for customer issues raised through operations. */
public class Complaint {

  public long id;
  public long tenantId;
  public String complaintNo;
  public long customerId;
  public Long workOrderId;
  public String category;
  public String description;
  public ComplaintStatus status;
  public String resolution;
  public int version;
  public Instant createdAt;

  public static Complaint create(
      long id, long tenantId, String complaintNo, long customerId, Long workOrderId,
      String category, String description, Instant now) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (complaintNo == null || complaintNo.isBlank()
        || category == null || category.isBlank()
        || description == null || description.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    Complaint complaint = new Complaint();
    complaint.id = id;
    complaint.tenantId = tenantId;
    complaint.complaintNo = complaintNo.trim();
    complaint.customerId = customerId;
    complaint.workOrderId = workOrderId;
    complaint.category = category.trim();
    complaint.description = description;
    complaint.status = ComplaintStatus.OPEN;
    complaint.version = 0;
    complaint.createdAt = now;
    return complaint;
  }

  public static Complaint rehydrate(
      long id, long tenantId, String complaintNo, long customerId, Long workOrderId,
      String category, String description, ComplaintStatus status, String resolution,
      int version, Instant createdAt) {
    Complaint complaint = new Complaint();
    complaint.id = id;
    complaint.tenantId = tenantId;
    complaint.complaintNo = complaintNo;
    complaint.customerId = customerId;
    complaint.workOrderId = workOrderId;
    complaint.category = category;
    complaint.description = description;
    complaint.status = status;
    complaint.resolution = resolution;
    complaint.version = version;
    complaint.createdAt = createdAt;
    return complaint;
  }

  public void startProcessing() {
    if (status != ComplaintStatus.OPEN) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = ComplaintStatus.PROCESSING;
    this.version++;
  }

  public void resolve(String resolution) {
    if (status != ComplaintStatus.PROCESSING) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    if (resolution == null || resolution.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    this.resolution = resolution.trim();
    this.status = ComplaintStatus.RESOLVED;
    this.version++;
  }

  public void close() {
    if (status != ComplaintStatus.RESOLVED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = ComplaintStatus.CLOSED;
    this.version++;
  }
}
