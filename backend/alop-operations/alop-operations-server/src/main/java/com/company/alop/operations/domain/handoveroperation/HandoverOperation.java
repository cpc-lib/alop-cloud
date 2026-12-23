package com.company.alop.operations.domain.handoveroperation;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.HandoverStatus;
import com.company.alop.operations.api.enums.HandoverType;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Handover operation aggregate enforcing V6.3 utility readings and parking handover facts. */
public class HandoverOperation {

  public record Evidence(String type, String value, Long fileId) {
    public Evidence {
      if (type == null || type.isBlank()) {
        throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
      }
      Objects.requireNonNull(value, "value must not be null");
    }
  }

  public long id;
  public long tenantId;
  public String handoverNo;
  public long agreementId;
  public long resourceUnitId;
  public HandoverType handoverType;
  public HandoverStatus status;
  public BigDecimal waterReading;
  public BigDecimal electricityReading;
  public boolean utilitySettled;
  public boolean fixedUtilityMode;
  public String parkingSpaceNo;
  public String vehiclePlateNo;
  public String accessDeviceStatus;
  public int version;
  public final List<Evidence> evidence = new ArrayList<>();

  public static HandoverOperation create(
      long id, long tenantId, String handoverNo, long agreementId, long resourceUnitId,
      HandoverType handoverType, boolean fixedUtilityMode) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || resourceUnitId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (handoverNo == null || handoverNo.isBlank() || handoverType == null) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    HandoverOperation order = new HandoverOperation();
    order.id = id;
    order.tenantId = tenantId;
    order.handoverNo = handoverNo.trim();
    order.agreementId = agreementId;
    order.resourceUnitId = resourceUnitId;
    order.handoverType = handoverType;
    order.status = HandoverStatus.DRAFT;
    order.fixedUtilityMode = fixedUtilityMode;
    order.version = 0;
    return order;
  }

  public static HandoverOperation rehydrate(
      long id, long tenantId, String handoverNo, long agreementId, long resourceUnitId,
      HandoverType handoverType, HandoverStatus status, BigDecimal waterReading,
      BigDecimal electricityReading, boolean utilitySettled, boolean fixedUtilityMode,
      String parkingSpaceNo, String vehiclePlateNo, String accessDeviceStatus, int version,
      List<Evidence> evidence) {
    HandoverOperation order = new HandoverOperation();
    order.id = id;
    order.tenantId = tenantId;
    order.handoverNo = handoverNo;
    order.agreementId = agreementId;
    order.resourceUnitId = resourceUnitId;
    order.handoverType = handoverType;
    order.status = status;
    order.waterReading = waterReading;
    order.electricityReading = electricityReading;
    order.utilitySettled = utilitySettled;
    order.fixedUtilityMode = fixedUtilityMode;
    order.parkingSpaceNo = parkingSpaceNo;
    order.vehiclePlateNo = vehiclePlateNo;
    order.accessDeviceStatus = accessDeviceStatus;
    order.version = version;
    if (evidence != null) {
      order.evidence.addAll(evidence);
    }
    return order;
  }

  public void start() {
    if (status != HandoverStatus.DRAFT) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = HandoverStatus.IN_PROGRESS;
    this.version++;
  }

  public void recordWaterReading(BigDecimal reading, Long evidenceFileId) {
    requireInProgress();
    this.waterReading = requireNonNegative(reading);
    evidence.add(new Evidence("WATER_READING", waterReading.toPlainString(), evidenceFileId));
    this.version++;
  }

  public void recordElectricityReading(BigDecimal reading, Long evidenceFileId) {
    requireInProgress();
    this.electricityReading = requireNonNegative(reading);
    evidence.add(new Evidence("ELECTRICITY_READING", electricityReading.toPlainString(), evidenceFileId));
    this.version++;
  }

  public void recordParkingHandover(
      String parkingSpaceNo, String vehiclePlateNo, String accessDeviceStatus) {
    requireInProgress();
    if (parkingSpaceNo == null || parkingSpaceNo.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    this.parkingSpaceNo = parkingSpaceNo.trim();
    this.vehiclePlateNo = vehiclePlateNo == null || vehiclePlateNo.isBlank() ? null : vehiclePlateNo.trim();
    this.accessDeviceStatus = accessDeviceStatus == null ? null : accessDeviceStatus.trim();
    this.version++;
  }

  public void markUtilitySettled() {
    requireInProgress();
    this.utilitySettled = true;
    this.version++;
  }

  public void submitConfirm() {
    if (status != HandoverStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    if (waterReading == null || electricityReading == null) {
      throw new BusinessException(OperationsErrors.HANDOVER_INCOMPLETE);
    }
    if (evidence.isEmpty()) {
      throw new BusinessException(OperationsErrors.HANDOVER_INCOMPLETE);
    }
    if (handoverType == HandoverType.MOVE_OUT && !utilitySettled && !fixedUtilityMode) {
      throw new BusinessException(OperationsErrors.HANDOVER_INCOMPLETE);
    }
    this.status = HandoverStatus.PENDING_CONFIRMATION;
    this.version++;
  }

  public void confirm() {
    if (status != HandoverStatus.PENDING_CONFIRMATION) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = HandoverStatus.COMPLETED;
    this.version++;
  }

  public void cancel() {
    if (status != HandoverStatus.DRAFT) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = HandoverStatus.CANCELLED;
    this.version++;
  }

  public void cancelBeforeFinal() {
    if (status != HandoverStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = HandoverStatus.CANCELLED;
    this.version++;
  }

  private void requireInProgress() {
    if (status != HandoverStatus.IN_PROGRESS) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
  }

  private static BigDecimal requireNonNegative(BigDecimal value) {
    if (value == null || value.signum() < 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    return value;
  }
}
