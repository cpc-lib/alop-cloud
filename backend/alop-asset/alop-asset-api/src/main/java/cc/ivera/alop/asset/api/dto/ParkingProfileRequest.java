package cc.ivera.alop.asset.api.dto;

import cc.ivera.alop.asset.api.enums.ParkingType;

public record ParkingProfileRequest(
    String parkingNo, String zone, String floorNo, ParkingType parkingType,
    Boolean indoor, Boolean chargingSupported, Long chargerMeterId, String vehicleSizeLimit) {
}
