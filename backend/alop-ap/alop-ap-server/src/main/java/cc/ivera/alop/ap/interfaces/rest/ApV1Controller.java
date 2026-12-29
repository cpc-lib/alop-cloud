package cc.ivera.alop.ap.interfaces.rest;

import cc.ivera.alop.ap.application.service.ApPayableService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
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
@DataScope(resourceType = "AP")
@RequestMapping("/api/admin/v1")
public class ApV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final ApPayableService service;

  public ApV1Controller(ApPayableService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record PayoutReq(int version, BigDecimal payoutAmount) {}

  public record CreateSupplierReq(
      String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String bankAccountToken) {}

  public record CreatePaymentRequestReq(
      String currency, List<ApPayableService.PaymentRequestItemCmd> items, String reason) {}

  public record SupplierListResponse(List<ApPayableService.SupplierView> items) {}
  public record PayableListResponse(List<ApPayableService.PayableView> items) {}
  public record PaymentRequestListResponse(List<ApPayableService.PaymentRequestView> items) {}
  public record PayableIdResponse(long payableId) {}

  @RequirePermission("ap:supplier:view")
  @GetMapping("/suppliers")
  public ResponseEntity<ApiEnvelope<SupplierListResponse>> listSuppliers(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new SupplierListResponse(service.listSuppliers(actor.tenantId())));
  }

  @RequirePermission("ap:supplier:manage")
  @PostMapping("/suppliers")
  public ResponseEntity<ApiEnvelope<ApPayableService.SupplierView>> createSupplier(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateSupplierReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createSupplier(
        actor.tenantId(), req.supplierNo(), req.supplierName(), req.supplierType(),
        req.taxNo(), req.bankName(), req.bankAccountToken()));
  }

  @RequirePermission("ap:payable:view")
  @GetMapping("/payables")
  public ResponseEntity<ApiEnvelope<PayableListResponse>> listPayables(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "supplierId", required = false) Long supplierId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new PayableListResponse(service.listPayables(actor.tenantId(), supplierId, status)));
  }

  @RequirePermission("ap:payable:view")
  @GetMapping("/payment-requests")
  public ResponseEntity<ApiEnvelope<PaymentRequestListResponse>> listPaymentRequests(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new PaymentRequestListResponse(service.listPaymentRequests(actor.tenantId(), status)));
  }

  @RequirePermission("ap:payment-request:create")
  @PostMapping("/payment-requests")
  public ResponseEntity<ApiEnvelope<ApPayableService.PaymentRequestView>> createPaymentRequest(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePaymentRequestReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createPaymentRequest(actor.tenantId(), req.currency(), req.items()));
  }

  @RequirePermission("ap:payout:execute")
  @PostMapping("/ap/payment-requests/{id}/execute")
  public ResponseEntity<ApiEnvelope<ApPayableService.PayoutOrderView>> executePaymentRequest(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.executePaymentRequest(actor.tenantId(), id));
  }

  @RequirePermission("ap:payout:execute")
  @PostMapping("/ap/payables/{payableId}/payout")
  public ResponseEntity<ApiEnvelope<PayableIdResponse>> payout(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("payableId") long payableId,
      @RequestBody PayoutReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.recordPayout(actor.tenantId(), payableId, req.version(), req.payoutAmount());
      return new PayableIdResponse(payableId);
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
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AP_UNAVAILABLE", "AP dependency unavailable", tid));
    }
  }
}
