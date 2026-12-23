package com.company.alop.asset.domain.specification;

import com.company.alop.asset.domain.parking.ParkingSpaceProfile;

public final class ParkingSpaceSpecification {
  private ParkingSpaceSpecification() { }

  public static boolean isLeaseable(ParkingSpaceProfile profile) {
    return profile != null;
  }
}
