package cc.ivera.alop.asset.domain.specification;

import cc.ivera.alop.asset.domain.parking.ParkingSpaceProfile;

public final class ParkingSpaceSpecification {
  private ParkingSpaceSpecification() { }

  public static boolean isLeaseable(ParkingSpaceProfile profile) {
    return profile != null;
  }
}
