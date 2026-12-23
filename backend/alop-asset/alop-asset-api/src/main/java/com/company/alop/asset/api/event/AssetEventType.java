package com.company.alop.asset.api.event;

public enum AssetEventType {
  RESOURCE_SOLD("asset.resource.sold.v1"),
  UTILITY_METER_READING_VERIFIED("asset.utility-meter.reading-verified.v1"),
  UTILITY_METER_READING_CORRECTED("asset.utility-meter.reading-corrected.v1"),
  PARKING_VEHICLE_BOUND("asset.parking.vehicle-bound.v1");

  private final String value;

  AssetEventType(String value) { this.value = value; }

  public String value() { return value; }
}
