package com.company.alop.file.domain.fileobject;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.domain.metadata.FileMetadata;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.file.domain.model.ObjectKey;
import com.company.alop.file.domain.virusscan.VirusScanStateMachine;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Aggregate root representing a tenant-scoped uploaded file and its scan/lifecycle state. */
public final class FileObject {

  private final long id;
  private final long tenantId;
  private final ObjectKey objectKey;
  private final FileMetadata metadata;
  private final VirusScanStatus virusScanStatus;
  private final FileStatus status;
  private final long uploadedBy;
  private final int version;
  private final Instant createdAt;
  private final Instant updatedAt;

  public FileObject(
      long id,
      long tenantId,
      ObjectKey objectKey,
      FileMetadata metadata,
      VirusScanStatus virusScanStatus,
      FileStatus status,
      long uploadedBy,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    if (id <= 0 || tenantId <= 0 || uploadedBy <= 0 || version < 0) {
      throw new BusinessException(FileErrors.INVALID_METADATA);
    }
    this.id = id;
    this.tenantId = tenantId;
    this.objectKey = Objects.requireNonNull(objectKey, "objectKey must not be null");
    this.objectKey.assertBelongsToTenant(tenantId);
    this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
    this.virusScanStatus = Objects.requireNonNull(virusScanStatus, "virusScanStatus must not be null");
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.uploadedBy = uploadedBy;
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public static FileObject initiate(
      long id, long tenantId, long uploadedBy, FileMetadata metadata, Instant now) {
    ObjectKey key = ObjectKey.forUpload(tenantId, id, metadata.originalName());
    return new FileObject(
        id, tenantId, key, metadata,
        VirusScanStatus.PENDING, FileStatus.PENDING, uploadedBy, 0, now, now);
  }

  public FileObject applyScanOutcome(VirusScanStatus result, Instant now) {
    VirusScanStateMachine.ScanTransition transition =
        VirusScanStateMachine.transition(this.virusScanStatus, result);
    return new FileObject(
        id, tenantId, objectKey, metadata,
        transition.scanStatus(), transition.fileStatus(),
        uploadedBy, version + 1, createdAt, Objects.requireNonNull(now, "now must not be null"));
  }

  public void assertTenant(long requestingTenantId) {
    if (this.tenantId != requestingTenantId) {
      throw new BusinessException(FileErrors.FILE_TENANT_MISMATCH);
    }
  }

  public void requireDownloadable() {
    if (this.status == FileStatus.QUARANTINED || this.virusScanStatus == VirusScanStatus.INFECTED) {
      throw new BusinessException(FileErrors.FILE_QUARANTINED);
    }
    if (!VirusScanStateMachine.canDownload(this.virusScanStatus, this.status)) {
      throw new BusinessException(FileErrors.VIRUS_SCAN_REQUIRED);
    }
  }

  public void requireBindable() {
    requireDownloadable();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public ObjectKey objectKey() { return objectKey; }
  public FileMetadata metadata() { return metadata; }
  public VirusScanStatus virusScanStatus() { return virusScanStatus; }
  public FileStatus status() { return status; }
  public long uploadedBy() { return uploadedBy; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
