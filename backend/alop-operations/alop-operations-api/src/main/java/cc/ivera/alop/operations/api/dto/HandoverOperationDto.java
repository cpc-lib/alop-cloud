package cc.ivera.alop.operations.api.dto;

import cc.ivera.alop.operations.api.enums.HandoverStatus;
import cc.ivera.alop.operations.api.enums.HandoverType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Published read model for a move-in / move-out handover operation (V6.3). */
public record HandoverOperationDto(
    long id,
    long tenantId,
    String handoverNo,
    long agreementId,
    long resourceUnitId,
    HandoverType handoverType,
    HandoverStatus status,
    BigDecimal waterReading,
    BigDecimal electricityReading,
    boolean utilitySettled,
    boolean fixedUtilityMode,
    String parkingSpaceNo,
    String vehiclePlateNo,
    String accessDeviceStatus,
    int version,
    List<Evidence> evidence) {

  public record Evidence(String type, String value, Long fileId) {}
}
