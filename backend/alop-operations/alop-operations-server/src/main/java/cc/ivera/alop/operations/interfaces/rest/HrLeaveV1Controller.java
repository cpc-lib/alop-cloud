package cc.ivera.alop.operations.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.operations.application.service.HrLeaveRequestService;
import java.util.List;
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

/** Strongly-typed REST endpoints for employee leave requests (/api/admin/v1/hr/leaves/**). */
@RestController
@DataScope(resourceType = "OPERATIONS")
@RequestMapping("/api/admin/v1/hr/leaves")
public class HrLeaveV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final HrLeaveRequestService service;

  public HrLeaveV1Controller(HrLeaveRequestService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record VersionReq(int version) {}
  public record RejectReq(int version, String reason) {}
  public record ItemsResponse<T>(List<T> items) {}

  @RequirePermission("asset:edit")
  @PostMapping
  public ResponseEntity<ApiEnvelope<HrLeaveRequestService.LeaveRequestView>> createDraft(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody HrLeaveRequestService.CreateLeaveCmd req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraft(actor.tenantId(), actor.userId(), req));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{requestId}/submit")
  public ResponseEntity<ApiEnvelope<HrLeaveRequestService.LeaveRequestView>> submit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("requestId") long requestId,
      @RequestBody VersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.submitForApproval(
        actor.tenantId(), actor.userId(), requestId, req.version()));
  }

  @RequirePermission("asset:approve")
  @PostMapping("/{requestId}/approve")
  public ResponseEntity<ApiEnvelope<HrLeaveRequestService.LeaveRequestView>> approve(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("requestId") long requestId,
      @RequestBody VersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.approve(
        actor.tenantId(), actor.userId(), requestId, req.version()));
  }

  @RequirePermission("asset:approve")
  @PostMapping("/{requestId}/reject")
  public ResponseEntity<ApiEnvelope<HrLeaveRequestService.LeaveRequestView>> reject(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("requestId") long requestId,
      @RequestBody RejectReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reject(
        actor.tenantId(), actor.userId(), requestId, req.version(), req.reason()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{requestId}/cancel")
  public ResponseEntity<ApiEnvelope<HrLeaveRequestService.LeaveRequestView>> cancel(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("requestId") long requestId,
      @RequestBody VersionReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.cancel(
        actor.tenantId(), actor.userId(), requestId, req.version()));
  }

  @RequirePermission("asset:view")
  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<ItemsResponse<HrLeaveRequestService.LeaveRequestView>>> listMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listMyRequests(actor.tenantId(), actor.userId(), limit)));
  }

  @RequirePermission("asset:approve")
  @GetMapping
  public ResponseEntity<ApiEnvelope<ItemsResponse<HrLeaveRequestService.LeaveRequestView>>> listAll(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listAllRequests(actor.tenantId(), status, limit)));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      return ResponseEntity.ok(ApiEnvelope.ok(action.run(), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Leave request service unavailable", tid));
    }
  }
}
