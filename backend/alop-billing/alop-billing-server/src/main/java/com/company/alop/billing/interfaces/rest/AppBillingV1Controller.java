package com.company.alop.billing.interfaces.rest;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMyBills(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      List<Map<String, Object>> rows = billingService.listCustomerBills(tenantId, actor.userId(), status);
      List<Map<String, Object>> items = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("billId", toLong(col(r, "id")));
        row.put("billNo", toStr(col(r, "bill_no")));
        row.put("agreementId", toLong(col(r, "agreement_id")));
        row.put("customerId", toLong(col(r, "customer_id")));
        row.put("payableAmount", toDecimal(col(r, "payable_amount")));
        row.put("dueDate", toLocalDate(col(r, "due_date")));
        row.put("status", toStr(col(r, "status")));
        row.put("version", toInt(col(r, "version")));
        items.add(row);
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "BILLING_UNAVAILABLE", "message", "App bill list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/{billId}")
  public ResponseEntity<Map<String, Object>> getMyBill(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("billId") long billId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try {
      BillingService.BillRecord bill = billingService.findBill(tenantId, billId).orElse(null);
      if (bill == null || bill.customerId() != actor.userId()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "BILL_NOT_FOUND", "message", "Bill not found", "traceId", tid));
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", bill));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "BILLING_UNAVAILABLE", "message", "App bill detail unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }

  private static LocalDate toLocalDate(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof Date d) return d.toLocalDate();
    if (val instanceof java.util.Date d) return d.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    return LocalDate.parse(String.valueOf(val));
  }
}
