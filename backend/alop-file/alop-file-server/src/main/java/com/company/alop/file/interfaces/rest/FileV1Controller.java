package com.company.alop.file.interfaces.rest;

import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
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

  public FileV1Controller(FileStorageService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record InitiateUploadReq(String bucket, String originalName, String contentType, long sizeBytes, String sha256) {}
  public record CompleteUploadReq(String scanResult, int version) {}
  public record BindFileReq(String businessType, long businessId, String tag) {}

  @RequirePermission("asset:edit")
  @PostMapping("/initiate")
  public ResponseEntity<Map<String, Object>> initiate(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody InitiateUploadReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.initiateUpload(
        actor.tenantId(), actor.userId(), req.bucket(), req.originalName(),
        req.contentType(), req.sizeBytes(), req.sha256()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{fileId}/complete")
  public ResponseEntity<Map<String, Object>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestBody CompleteUploadReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.completeUpload(
        actor.tenantId(), fileId, req.scanResult(), req.version()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{fileId}/bind")
  public ResponseEntity<Map<String, Object>> bind(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("fileId") long fileId,
      @RequestBody BindFileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.bindFile(
        actor.tenantId(), actor.userId(), fileId, req.businessType(), req.businessId(), req.tag()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/bindings")
  public ResponseEntity<Map<String, Object>> listBindings(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("businessType") String businessType,
      @RequestParam("businessId") long businessId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.listBindings(actor.tenantId(), businessType, businessId));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "FILE_UNAVAILABLE", "message", "File dependency unavailable", "traceId", tid));
    }
  }
}
