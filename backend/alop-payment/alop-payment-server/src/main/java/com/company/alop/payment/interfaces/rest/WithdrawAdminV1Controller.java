package com.company.alop.payment.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.payment.application.service.WithdrawOrderService;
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
@DataScope(resourceType = "PAYMENT")
@RequestMapping("/api/admin/v1/withdraws")
public class WithdrawAdminV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final WithdrawOrderService service;

  public WithdrawAdminV1Controller(WithdrawOrderService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record DispatchReq(int version, String rawPayeeAccount) {}

  public record ReconcileReq(int version) {}

  @RequirePermission("payment:refund:approve")
  @GetMapping
  public ResponseEntity<Map<String, Object>> list(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listAllWithdraws(actor.tenantId(), status, limit)));
  }

  @RequirePermission("payment:refund:approve")
  @PostMapping("/{withdrawId}/dispatch")
  public ResponseEntity<Map<String, Object>> dispatch(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("withdrawId") long withdrawId,
      @RequestBody DispatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.approveAndDispatch(
        actor.tenantId(), withdrawId, req.version(), actor.userId(), req.rawPayeeAccount()));
  }

  @RequirePermission("payment:refund:approve")
  @PostMapping("/{withdrawId}/reconcile-unknown")
  public ResponseEntity<Map<String, Object>> reconcileUnknown(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("withdrawId") long withdrawId,
      @RequestBody ReconcileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reconcileUnknown(actor.tenantId(), withdrawId, req.version()));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, Action<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      if (data != null) {
        body.put("data", data);
      }
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage(), "traceId", tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "WITHDRAW_UNAVAILABLE", "message", "Withdraw service unavailable", "traceId", tid));
    }
  }
}
