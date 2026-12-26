package cc.ivera.alop.payment.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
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

/**
 * Customer / technician app-portal withdraw & deposit refund endpoints (/api/app/v1/withdraws/**).
 * Strictly isolated by actor.userId().
 */
@RestController
@RequestMapping("/api/app/v1/withdraws")
public class WithdrawAppV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final WithdrawOrderService service;

  public WithdrawAppV1Controller(WithdrawOrderService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record ConfirmReceiptReq(int version) {}

  public record ItemsResponse<T>(List<T> items) {}

  @PostMapping
  public ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody WithdrawOrderService.CreateWithdrawCmd req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createWithdrawRequest(actor.tenantId(), actor.userId(), req));
  }

  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<ItemsResponse<WithdrawOrderService.WithdrawOrderView>>> listMine(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "limit", defaultValue = "30") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ItemsResponse<>(
        service.listMyWithdraws(actor.tenantId(), actor.userId(), limit)));
  }

  @PostMapping("/{withdrawId}/confirm-receipt")
  public ResponseEntity<ApiEnvelope<WithdrawOrderService.WithdrawOrderView>> confirmReceipt(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("withdrawId") long withdrawId,
      @RequestBody ConfirmReceiptReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.confirmUserReceipt(
        actor.tenantId(), actor.userId(), withdrawId, req.version()));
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
