package cc.ivera.alop.asset.domain.specification;

import cc.ivera.alop.asset.domain.meter.MeterReading;

public final class MeterReadingSpecification {
  private MeterReadingSpecification() { }

  public static boolean isBillable(MeterReading reading) {
    return reading != null && (reading.status() == MeterReading.Status.VERIFIED
        || reading.status() == MeterReading.Status.BILLED);
  }
}
