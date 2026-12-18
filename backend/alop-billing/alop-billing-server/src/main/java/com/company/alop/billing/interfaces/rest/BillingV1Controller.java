package com.company.alop.billing.interfaces.rest;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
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
@DataScope(resourceType = "BILL")
@RequestMapping("/api/admin/v1/bills")
public class BillingV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final BillingService service;

  public BillingV1Controller(BillingService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateBillReq(
      String billNo, long agreementId, long customerId,
      Instant periodStart, Instant periodEnd, LocalDate dueDate,
      List<BillingService.BillItemCmd> items) {}

  @RequirePermission("billing:property-fee:manage")
  @PostMapping
  public ResponseEntity<Map<String, Object>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateBillReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createDraftBill(
        actor.tenantId(), req.billNo(), req.agreementId(), req.customerId(),
        req.periodStart(), req.periodEnd(), req.dueDate(), req.items()));
  }

  @RequirePermission("finance:receivable:view")
  @GetMapping("/{billId}")
  public ResponseEntity<Map<String, Object>> getBill(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("billId") long billId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.findBill(actor.tenantId(), billId)
        .orElseThrow(() -> new BusinessException(com.company.alop.framework.common.error.CommonErrors.TENANT_ACCESS_DENIED)));
  }

  @RequirePermission("billing:property-fee:manage")
  @PostMapping("/{billId}/issue")
  public ResponseEntity<Map<String, Object>> issue(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("billId") long billId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.issueBill(actor.tenantId(), billId, version);
      return Map.of("billId", billId, "status", "ISSUED");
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
      if (data != null) body.put("data", data);
      return ResponseEntity.ok(body);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage(), "traceId", tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "BILLING_UNAVAILABLE", "message", "Billing dependency unavailable", "traceId", tid));
    }
  }
}
