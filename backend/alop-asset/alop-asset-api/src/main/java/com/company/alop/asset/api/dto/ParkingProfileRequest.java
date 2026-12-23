package com.company.alop.asset.api.dto;

import com.company.alop.asset.api.enums.ParkingType;

public record ParkingProfileRequest(
    String parkingNo, String zone, String floorNo, ParkingType parkingType,
    Boolean indoor, Boolean chargingSupported, Long chargerMeterId, String vehicleSizeLimit) {
}
