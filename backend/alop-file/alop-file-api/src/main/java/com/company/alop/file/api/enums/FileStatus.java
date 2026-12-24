package com.company.alop.file.api.enums;

/** Lifecycle status of a stored file object. */
public enum FileStatus {
  PENDING,
  AVAILABLE,
  QUARANTINED,
  DELETED;

  public boolean isDownloadable() {
    return this == AVAILABLE;
  }

  public boolean isBindable() {
    return this == AVAILABLE;
  }

  public static FileStatus fromWire(String raw) {
    if (raw == null || raw.isBlank()) {
      return PENDING;
    }
    return FileStatus.valueOf(raw.trim().toUpperCase());
  }
}
