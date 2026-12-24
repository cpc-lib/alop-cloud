package com.company.alop.file.api.enums;

/** Malware/virus scanning status of a stored file object. */
public enum VirusScanStatus {
  PENDING,
  CLEAN,
  INFECTED,
  FAILED;

  public boolean isTerminal() {
    return this == CLEAN || this == INFECTED;
  }

  public static VirusScanStatus fromWire(String raw) {
    if (raw == null || raw.isBlank()) {
      return PENDING;
    }
    return VirusScanStatus.valueOf(raw.trim().toUpperCase());
  }
}
