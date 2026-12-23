package com.company.alop.asset.domain.specification;

import com.company.alop.asset.domain.meter.MeterReading;

public final class MeterReadingSpecification {
  private MeterReadingSpecification() { }

  public static boolean isBillable(MeterReading reading) {
    return reading != null && (reading.status() == MeterReading.Status.VERIFIED
        || reading.status() == MeterReading.Status.BILLED);
  }
}
