package com.company.alop.file.domain.virusscan;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.util.Objects;

/**
 * Pure domain state machine governing virus scan transitions and derived {@link FileStatus}.
 *
 * <ul>
 *   <li>{@code PENDING -> CLEAN} promotes file to {@code AVAILABLE}</li>
 *   <li>{@code PENDING -> INFECTED} quarantines file to {@code QUARANTINED}</li>
 *   <li>{@code PENDING -> FAILED} keeps file {@code PENDING} (retryable)</li>
 *   <li>{@code FAILED -> CLEAN | INFECTED | FAILED} allows retry after transient scanner outage</li>
 *   <li>Terminal states ({@code CLEAN}, {@code INFECTED}) reject further scan transitions</li>
 * </ul>
 */
public final class VirusScanStateMachine {

  public record ScanTransition(VirusScanStatus scanStatus, FileStatus fileStatus) {}

  private VirusScanStateMachine() {
  }

  public static ScanTransition transition(VirusScanStatus currentScan, VirusScanStatus targetScan) {
    Objects.requireNonNull(currentScan, "currentScan must not be null");
    Objects.requireNonNull(targetScan, "targetScan must not be null");
    if (currentScan.isTerminal()) {
      throw new BusinessException(FileErrors.INVALID_SCAN_TRANSITION);
    }
    return switch (targetScan) {
      case CLEAN -> new ScanTransition(VirusScanStatus.CLEAN, FileStatus.AVAILABLE);
      case INFECTED -> new ScanTransition(VirusScanStatus.INFECTED, FileStatus.QUARANTINED);
      case FAILED -> new ScanTransition(VirusScanStatus.FAILED, FileStatus.PENDING);
      case PENDING -> throw new BusinessException(FileErrors.INVALID_SCAN_TRANSITION);
    };
  }

  public static boolean canDownload(VirusScanStatus scanStatus, FileStatus fileStatus) {
    return scanStatus == VirusScanStatus.CLEAN && fileStatus == FileStatus.AVAILABLE;
  }
}
