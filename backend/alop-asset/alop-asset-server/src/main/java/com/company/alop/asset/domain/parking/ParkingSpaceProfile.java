package com.company.alop.asset.domain.parking;

import com.company.alop.asset.api.enums.ParkingType;

public record ParkingSpaceProfile(
    long id, long tenantId, long resourceUnitId, String parkingNo, String zone, String floorNo,
    ParkingType parkingType, boolean indoor, boolean chargingSupported, Long chargerMeterId,
    String vehicleSizeLimit, int version) {
  public ParkingSpaceProfile {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (parkingNo == null || parkingNo.isBlank() || parkingType == null) {
      throw new IllegalArgumentException("parkingNo and parkingType are required");
    }
    if (parkingType == ParkingType.EV_CHARGING && !chargingSupported) {
      throw new IllegalArgumentException("EV_CHARGING parking must support charging");
    }
    parkingNo = parkingNo.trim();
  }
}
