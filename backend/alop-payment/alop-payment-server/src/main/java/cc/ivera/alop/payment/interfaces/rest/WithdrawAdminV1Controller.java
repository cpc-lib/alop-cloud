package cc.ivera.alop.payment.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.payment.application.service.WithdrawOrderService;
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

  public record ConfirmBankReceiptReq(int version, String bankReceiptNo, String remark) {}

  public record ReconcileReq(int version) {}

  public record ItemsResponse<T>(List<T> items) {}

  @RequirePermission("payment:refund:approve")
  @GetMapping
  public ResponseEntity<ApiEnvelope<ItemsResponse<WithdrawOrderService.WithdrawOrderView>>> list(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(service.listAllWithdraws(actor.tenantId(), status, limit)));
  }

  @RequirePermission("payment:refund:approve")
  @PostMapping("/{withdrawId}/dispatch")
  public ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> dispatch(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("withdrawId") long withdrawId,
      @RequestBody DispatchReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.approveAndDispatch(
        actor.tenantId(), withdrawId, req.version(), actor.userId(), req.rawPayeeAccount()));
  }

  @RequirePermission("payment:refund:approve")
  @PostMapping("/{withdrawId}/confirm-bank-receipt")
  public ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> confirmBankReceipt(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("withdrawId") long withdrawId,
      @RequestBody ConfirmBankReceiptReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmBankReceipt(
        actor.tenantId(), withdrawId, req.version(), actor.userId(), req.bankReceiptNo(), req.remark()));
  }

  @RequirePermission("payment:refund:approve")
  @PostMapping("/{withdrawId}/reconcile-unknown")
  public ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> reconcileUnknown(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("withdrawId") long withdrawId,
      @RequestBody ReconcileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.reconcileUnknown(actor.tenantId(), withdrawId, req.version()));
  }

  @FunctionalInterface
  private interface Action<T> { T run(); }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, Action<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("WITHDRAW_UNAVAILABLE", "Withdraw service unavailable", tid));
    }
  }
}
