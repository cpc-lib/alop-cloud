package com.company.alop.ap.interfaces.rest;

import com.company.alop.ap.application.service.ApPayableService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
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

  @RequirePermission("ap:supplier:view")
  @GetMapping("/suppliers")
  public ResponseEntity<Map<String, Object>> listSuppliers(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listSuppliers(actor.tenantId())));
  }

  @RequirePermission("ap:supplier:manage")
  @PostMapping("/suppliers")
  public ResponseEntity<Map<String, Object>> createSupplier(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateSupplierReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createSupplier(
        actor.tenantId(), req.supplierNo(), req.supplierName(), req.supplierType(),
        req.taxNo(), req.bankName(), req.bankAccountToken()));
  }

  @RequirePermission("ap:payable:view")
  @GetMapping("/payables")
  public ResponseEntity<Map<String, Object>> listPayables(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "supplierId", required = false) Long supplierId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listPayables(actor.tenantId(), supplierId, status)));
  }

  @RequirePermission("ap:payment-request:create")
  @PostMapping("/payment-requests")
  public ResponseEntity<Map<String, Object>> createPaymentRequest(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreatePaymentRequestReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createPaymentRequest(actor.tenantId(), req.currency(), req.items()));
  }

  @RequirePermission("ap:payout:execute")
  @PostMapping("/ap/payment-requests/{id}/execute")
  public ResponseEntity<Map<String, Object>> executePaymentRequest(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("id") long id,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.executePaymentRequest(actor.tenantId(), id));
  }

  @RequirePermission("ap:payout:execute")
  @PostMapping("/ap/payables/{payableId}/payout")
  public ResponseEntity<Map<String, Object>> payout(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("payableId") long payableId,
      @RequestBody PayoutReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.recordPayout(actor.tenantId(), payableId, req.version(), req.payoutAmount());
      return Map.of("payableId", payableId);
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static ResponseEntity<Map<String, Object>> execute(String traceId, SqlAction<?> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      Object data = action.run();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0"); body.put("message", "success"); body.put("traceId", tid);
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
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "AP_UNAVAILABLE", "message", "AP dependency unavailable", "traceId", tid));
    }
  }
}
