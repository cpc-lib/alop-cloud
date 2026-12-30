package cc.ivera.alop.file.interfaces.rest;

import cc.ivera.alop.file.application.service.FileStorageService;
import cc.ivera.alop.file.application.service.ObjectStoragePresignPort;
import cc.ivera.alop.file.application.service.VirusScanPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "FILE")
@RequestMapping("/api/admin/v1/files")
public class FileV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final FileStorageService service;
  private final ObjectProvider<ObjectStoragePresignPort> presignPortProvider;
  private final ObjectProvider<VirusScanPort> virusScanPortProvider;

  public FileV1Controller(FileStorageService service) {
    this(service, null, null);
  }

  @Autowired
  public FileV1Controller(
      FileStorageService service,
      ObjectProvider<ObjectStoragePresignPort> presignPortProvider,
      ObjectProvider<VirusScanPort> virusScanPortProvider) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.presignPortProvider = presignPortProvider;
    this.virusScanPortProvider = virusScanPortProvider;
  }

  public record InitiateUploadReq(String bucket, String originalName, String contentType, long sizeBytes, String sha256) {}
  public record CompleteUploadReq(String scanResult, int version) {}
  public record BindFileReq(String businessType, long businessId, String tag) {}

  public record PendingScanResponse(long fileId, String status, String virusScanStatus, String detail) {}

  @RequirePermission("asset:edit")
  @PostMapping("/initiate")
  public ResponseEntity<ApiEnvelope<FileStorageService.FileObjectRecord>> initiate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody InitiateUploadReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.initiateUpload(
        actor.tenantId(), actor.userId(), req.bucket(), req.originalName(),
        req.contentType(), req.sizeBytes(), req.sha256()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{fileId}/complete")
  public ResponseEntity<ApiEnvelope<FileStorageService.FileObjectRecord>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestBody CompleteUploadReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.completeUpload(
        actor.tenantId(), fileId, req.scanResult(), req.version()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{fileId}/bind")
  public ResponseEntity<ApiEnvelope<FileStorageService.FileBindingRecord>> bind(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestBody BindFileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.bindFile(
        actor.tenantId(), actor.userId(), fileId, req.businessType(), req.businessId(), req.tag()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/bindings")
  public ResponseEntity<ApiEnvelope<List<FileStorageService.FileBindingRecord>>> listBindings(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("businessType") String businessType,
      @RequestParam("businessId") long businessId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listBindings(actor.tenantId(), businessType, businessId));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{fileId}/presign-upload")
  public ResponseEntity<ApiEnvelope<ObjectStoragePresignPort.PresignedUrl>> presignUpload(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestParam(value = "expiresSeconds", defaultValue = "900") int expiresSeconds,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      FileStorageService.FileObjectRecord file = service.findFileForTenant(actor.tenantId(), fileId);
      if (!"PENDING".equals(file.status())) {
        throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
      }
      ObjectStoragePresignPort port = presignPortProvider == null
          ? ObjectStoragePresignPort.unconfigured()
          : presignPortProvider.getIfAvailable(ObjectStoragePresignPort::unconfigured);
      return port.presignPut(file.bucket(), file.objectKey(), file.contentType(), expiresSeconds);
    });
  }

  @RequirePermission("asset:view")
  @GetMapping("/{fileId}/presign-download")
  public ResponseEntity<ApiEnvelope<ObjectStoragePresignPort.PresignedUrl>> presignDownload(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestParam(value = "expiresSeconds", defaultValue = "300") int expiresSeconds,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      FileStorageService.FileObjectRecord file = service.findFileForTenant(actor.tenantId(), fileId);
      if (!"AVAILABLE".equals(file.status())) {
        throw new BusinessException(CommonErrors.TENANT_INVALID_STATE);
      }
      ObjectStoragePresignPort port = presignPortProvider == null
          ? ObjectStoragePresignPort.unconfigured()
          : presignPortProvider.getIfAvailable(ObjectStoragePresignPort::unconfigured);
      return port.presignGet(file.bucket(), file.objectKey(), expiresSeconds);
    });
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{fileId}/scan")
  public ResponseEntity<ApiEnvelope<Object>> triggerScan(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      FileStorageService.FileObjectRecord file = service.findFileForTenant(actor.tenantId(), fileId);
      VirusScanPort scanner = virusScanPortProvider == null
          ? VirusScanPort.pendingOnly()
          : virusScanPortProvider.getIfAvailable(VirusScanPort::pendingOnly);
      VirusScanPort.ScanOutcome outcome = scanner.scanObject(file.bucket(), file.objectKey(), file.sha256());
      if ("CLEAN".equalsIgnoreCase(outcome.status()) || "INFECTED".equalsIgnoreCase(outcome.status())) {
        return service.completeUpload(actor.tenantId(), fileId, outcome.status(), file.version());
      }
      return new PendingScanResponse(fileId, file.status(), "PENDING",
          outcome.detail() == null ? "" : outcome.detail());
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("FILE_UNAVAILABLE", "File dependency unavailable", tid));
    }
  }
}
