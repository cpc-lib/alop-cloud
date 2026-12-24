package com.company.alop.file.domain.service;

import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.domain.binding.FileBinding;
import com.company.alop.file.domain.event.FileDomainEvent;
import com.company.alop.file.domain.fileobject.FileObject;
import com.company.alop.file.domain.metadata.FileMetadata;
import com.company.alop.file.domain.quota.TenantStorageQuota;
import com.company.alop.file.domain.specification.FileUploadSpecification;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain service coordinating multi-aggregate invariants:
 * upload spec + quota reservation, scan transition + event emission, and bind eligibility.
 */
public final class FileLifecycleDomainService {

  private final FileUploadSpecification uploadSpecification;

  public FileLifecycleDomainService() {
    this(new FileUploadSpecification());
  }

  public FileLifecycleDomainService(FileUploadSpecification uploadSpecification) {
    this.uploadSpecification = Objects.requireNonNull(uploadSpecification, "uploadSpecification must not be null");
  }

  public record InitiateResult(
      FileObject fileObject,
      TenantStorageQuota updatedQuota,
      FileDomainEvent.FileMetadataRecorded event) {}

  public record ScanResult(
      FileObject fileObject,
      FileDomainEvent.FileScanTransitioned event) {}

  public record BindResult(
      FileBinding binding,
      FileDomainEvent.FileEntityBound event) {}

  public InitiateResult initiate(
      long fileId,
      long tenantId,
      long userId,
      FileMetadata metadata,
      TenantStorageQuota currentQuota,
      Instant now) {
    uploadSpecification.verify(tenantId, userId, metadata);
    TenantStorageQuota updatedQuota = currentQuota == null ? null : currentQuota.reserve(metadata.sizeBytes());
    FileObject file = FileObject.initiate(fileId, tenantId, userId, metadata, now);
    FileDomainEvent.FileMetadataRecorded event = new FileDomainEvent.FileMetadataRecorded(
        tenantId, file.id(), metadata.bucket(), file.objectKey().value(),
        metadata.contentType(), metadata.sizeBytes(), metadata.sha256(), now);
    return new InitiateResult(file, updatedQuota, event);
  }

  public ScanResult recordScanOutcome(
      FileObject file, long requestingTenantId, VirusScanStatus outcome, String detail, Instant now) {
    Objects.requireNonNull(file, "file must not be null");
    file.assertTenant(requestingTenantId);
    FileObject updated = file.applyScanOutcome(outcome, now);
    FileDomainEvent.FileScanTransitioned event = new FileDomainEvent.FileScanTransitioned(
        updated.tenantId(), updated.id(), updated.virusScanStatus(), updated.status(),
        detail == null ? "" : detail, updated.version(), now);
    return new ScanResult(updated, event);
  }

  public BindResult bind(
      long bindingId,
      long requestingTenantId,
      long userId,
      FileObject file,
      String businessType,
      long businessId,
      String tag,
      Instant now) {
    Objects.requireNonNull(file, "file must not be null");
    file.assertTenant(requestingTenantId);
    file.requireBindable();
    FileBinding binding = new FileBinding(
        bindingId, requestingTenantId, file.id(), businessType, businessId, tag, userId, now);
    FileDomainEvent.FileEntityBound event = new FileDomainEvent.FileEntityBound(
        requestingTenantId, file.id(), binding.id(), binding.businessType(),
        binding.businessId(), binding.tag(), userId, now);
    return new BindResult(binding, event);
  }
}
