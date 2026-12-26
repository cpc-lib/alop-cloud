package cc.ivera.alop.billing.interfaces.rest;

import cc.ivera.alop.billing.application.service.BillingService;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal bill endpoints (/api/app/v1/bills/**). */
@RestController
@RequestMapping("/api/app/v1/bills")
public class AppBillingV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final BillingService billingService;

  @Autowired
  public AppBillingV1Controller(BillingService billingService) {
    this.billingService = Objects.requireNonNull(billingService, "billingService must not be null");
  }

  public AppBillingV1Controller(BillingService billingService, DataSource dataSource) {
    this(billingService);
    Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record CustomerBillItem(
      long billId, String billNo, long agreementId, long customerId,
      BigDecimal payableAmount, LocalDate dueDate, String status, int version) {}

  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<List<CustomerBillItem>>> listMyBills(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      List<CustomerBillItem> items = billingService.listCustomerBills(tenantId, actor.userId(), status).stream()
          .map(r -> new CustomerBillItem(
              r.id(), r.billNo(), r.agreementId(), r.customerId(),
              r.payableAmount(), r.dueDate(), r.status(), r.version()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("BILLING_UNAVAILABLE", "App bill list unavailable", tid));
    }
  }

  @GetMapping("/{billId}")
  public ResponseEntity<ApiEnvelope<BillingService.BillRecord>> getMyBill(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("billId") long billId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      BillingService.BillRecord bill = billingService.findBill(tenantId, billId).orElse(null);
      if (bill == null || bill.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("BILL_NOT_FOUND", "Bill not found", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(bill, tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("BILLING_UNAVAILABLE", "App bill detail unavailable", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
