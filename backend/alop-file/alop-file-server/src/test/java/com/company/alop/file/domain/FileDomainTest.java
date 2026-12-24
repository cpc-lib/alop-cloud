package com.company.alop.file.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.domain.binding.FileBinding;
import com.company.alop.file.domain.fileobject.FileObject;
import com.company.alop.file.domain.metadata.FileMetadata;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.file.domain.model.ObjectKey;
import com.company.alop.file.domain.policy.PresignedUrlPolicy;
import com.company.alop.file.domain.quota.TenantStorageQuota;
import com.company.alop.file.domain.service.FileLifecycleDomainService;
import com.company.alop.file.domain.specification.FileUploadSpecification;
import com.company.alop.file.domain.virusscan.VirusScanStateMachine;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class FileDomainTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void objectKeyEnforcesTenantNamespaceAndRejectsTraversal() {
    ObjectKey key = ObjectKey.forUpload(42L, 1001L, "folder/lease contract (1).pdf");
    assertEquals("t-42/uploads/1001/lease_contract__1_.pdf", key.value());
    assertTrue(key.belongsToTenant(42L));
    assertFalse(key.belongsToTenant(99L));
    assertEquals(FileErrors.FILE_TENANT_MISMATCH.code(),
        assertThrows(BusinessException.class, () -> key.assertBelongsToTenant(99L)).error().code());

    assertThrows(BusinessException.class, () -> new ObjectKey("../secret.pdf"));
    assertThrows(BusinessException.class, () -> new ObjectKey("/leading/slash.pdf"));
    assertThrows(BusinessException.class, () -> new ObjectKey("t-1\\back\\slash.pdf"));
    assertThrows(BusinessException.class, () -> new ObjectKey("   "));
  }

  @Test
  void fileMetadataDefaultsAndValidatesInputs() {
    FileMetadata meta = new FileMetadata("", "  report.pdf ", "", 512L, " abc ");
    assertEquals(FileMetadata.DEFAULT_BUCKET, meta.bucket());
    assertEquals("report.pdf", meta.originalName());
    assertEquals(FileMetadata.DEFAULT_CONTENT_TYPE, meta.contentType());
    assertEquals("abc", meta.sha256());

    assertThrows(BusinessException.class, () -> new FileMetadata("b", " ", "text/plain", 10L, ""));
    assertThrows(BusinessException.class, () -> new FileMetadata("b", "a.txt", "text/plain", 0L, ""));
    assertThrows(BusinessException.class, () -> new FileMetadata("bad/bucket", "a.txt", "text/plain", 10L, ""));
  }

  @Test
  void quotaReservationIncrementsVersionAndRejectsOverflow() {
    TenantStorageQuota quota = new TenantStorageQuota(10L, 1024L, 512L, 3);
    assertEquals(512L, quota.remainingBytes());
    assertTrue(quota.canReserve(512L));
    assertFalse(quota.canReserve(513L));

    TenantStorageQuota next = quota.reserve(256L);
    assertEquals(768L, next.usedStorageBytes());
    assertEquals(4, next.version());

    assertEquals(CommonErrors.TENANT_QUOTA_EXCEEDED.code(),
        assertThrows(BusinessException.class, () -> next.reserve(300L)).error().code());
  }

  @Test
  void virusScanStateMachineAllowsValidTransitionsAndBlocksTerminalOverrides() {
    var clean = VirusScanStateMachine.transition(VirusScanStatus.PENDING, VirusScanStatus.CLEAN);
    assertEquals(VirusScanStatus.CLEAN, clean.scanStatus());
    assertEquals(FileStatus.AVAILABLE, clean.fileStatus());
    assertTrue(VirusScanStateMachine.canDownload(clean.scanStatus(), clean.fileStatus()));

    var infected = VirusScanStateMachine.transition(VirusScanStatus.PENDING, VirusScanStatus.INFECTED);
    assertEquals(VirusScanStatus.INFECTED, infected.scanStatus());
    assertEquals(FileStatus.QUARANTINED, infected.fileStatus());
    assertFalse(VirusScanStateMachine.canDownload(infected.scanStatus(), infected.fileStatus()));

    var retryableFail = VirusScanStateMachine.transition(VirusScanStatus.PENDING, VirusScanStatus.FAILED);
    assertEquals(FileStatus.PENDING, retryableFail.fileStatus());
    var retriedClean = VirusScanStateMachine.transition(VirusScanStatus.FAILED, VirusScanStatus.CLEAN);
    assertEquals(FileStatus.AVAILABLE, retriedClean.fileStatus());

    assertEquals(FileErrors.INVALID_SCAN_TRANSITION.code(),
        assertThrows(BusinessException.class,
            () -> VirusScanStateMachine.transition(VirusScanStatus.CLEAN, VirusScanStatus.INFECTED))
            .error().code());
    assertEquals(FileErrors.INVALID_SCAN_TRANSITION.code(),
        assertThrows(BusinessException.class,
            () -> VirusScanStateMachine.transition(VirusScanStatus.INFECTED, VirusScanStatus.CLEAN))
            .error().code());
    assertEquals(FileErrors.INVALID_SCAN_TRANSITION.code(),
        assertThrows(BusinessException.class,
            () -> VirusScanStateMachine.transition(VirusScanStatus.PENDING, VirusScanStatus.PENDING))
            .error().code());
  }

  @Test
  void presignedUrlPolicyClampsTtlAndEnforcesScanAndTenantGates() {
    assertEquals(60, PresignedUrlPolicy.clampTtlSeconds(5));
    assertEquals(3600, PresignedUrlPolicy.clampTtlSeconds(99999));
    assertEquals(300, PresignedUrlPolicy.clampTtlSeconds(300));

    FileMetadata meta = new FileMetadata("alop", "contract.pdf", "application/pdf", 200L, "sha");
    FileObject pending = FileObject.initiate(1L, 10L, 2L, meta, NOW);
    assertEquals(60, PresignedUrlPolicy.authorizeUpload(10L, pending.objectKey(), 10));
    assertEquals(FileErrors.FILE_TENANT_MISMATCH.code(),
        assertThrows(BusinessException.class,
            () -> PresignedUrlPolicy.authorizeUpload(99L, pending.objectKey(), 300)).error().code());
    assertEquals(FileErrors.VIRUS_SCAN_REQUIRED.code(),
        assertThrows(BusinessException.class,
            () -> PresignedUrlPolicy.authorizeDownload(10L, pending, 300)).error().code());

    FileObject clean = pending.applyScanOutcome(VirusScanStatus.CLEAN, NOW.plusSeconds(1));
    assertEquals(1, clean.version());
    assertEquals(300, PresignedUrlPolicy.authorizeDownload(10L, clean, 300));

    FileObject quarantined = pending.applyScanOutcome(VirusScanStatus.INFECTED, NOW.plusSeconds(1));
    assertEquals(FileErrors.FILE_QUARANTINED.code(),
        assertThrows(BusinessException.class,
            () -> PresignedUrlPolicy.authorizeDownload(10L, quarantined, 300)).error().code());
  }

  @Test
  void lifecycleDomainServiceCoordinatesInitiateScanAndBind() {
    FileLifecycleDomainService domain = new FileLifecycleDomainService(new FileUploadSpecification(1024L));
    FileMetadata ok = new FileMetadata("docs", "id.png", "image/png", 500L, "hash");
    TenantStorageQuota quota = new TenantStorageQuota(7L, 1000L, 100L, 0);

    var initiated = domain.initiate(100L, 7L, 3L, ok, quota, NOW);
    assertEquals(600L, initiated.updatedQuota().usedStorageBytes());
    assertEquals(1, initiated.updatedQuota().version());
    assertEquals(initiated.fileObject().objectKey().value(), initiated.event().objectKey());

    FileMetadata tooLarge = new FileMetadata("docs", "big.zip", "application/zip", 2048L, "h");
    assertEquals(FileErrors.FILE_SIZE_LIMIT_EXCEEDED.code(),
        assertThrows(BusinessException.class,
            () -> domain.initiate(101L, 7L, 3L, tooLarge, quota, NOW)).error().code());

    var scanned = domain.recordScanOutcome(initiated.fileObject(), 7L, VirusScanStatus.CLEAN, "ok", NOW.plusSeconds(2));
    assertEquals(FileStatus.AVAILABLE, scanned.fileObject().status());
    assertEquals("ok", scanned.event().detail());

    var bound = domain.bind(200L, 7L, 3L, scanned.fileObject(), "AGREEMENT", 55L, "", NOW.plusSeconds(3));
    assertEquals(FileBinding.DEFAULT_TAG, bound.binding().tag());
    assertEquals(55L, bound.event().businessId());
  }
}
