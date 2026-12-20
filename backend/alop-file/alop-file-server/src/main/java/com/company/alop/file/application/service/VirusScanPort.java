package com.company.alop.file.application.service;

/**
 * Anticorruption port for external virus/malware scanning (e.g., ClamAV REST proxy / ICAP bridge).
 * Unconfigured adapters must return {@code PENDING} rather than fabricating {@code CLEAN}.
 */
@FunctionalInterface
public interface VirusScanPort {

  record ScanOutcome(String status, String detail) {
    public static ScanOutcome pending() {
      return new ScanOutcome("PENDING", "Virus scan provider not configured");
    }
  }

  ScanOutcome scanObject(String bucket, String objectKey, String sha256);

  static VirusScanPort pendingOnly() {
    return (bucket, objectKey, sha256) -> ScanOutcome.pending();
  }
}
