package com.company.alop.invoice.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.sql.SQLException;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal invoice endpoints (/api/app/v1/invoices/**). */
@RestController
@RequestMapping("/api/app/v1/invoices")
public class AppInvoiceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final InvoiceService invoiceService;

  @Autowired
  public AppInvoiceV1Controller(InvoiceService invoiceService) {
    this.invoiceService = Objects.requireNonNull(invoiceService, "invoiceService must not be null");
  }

  public AppInvoiceV1Controller(InvoiceService invoiceService, DataSource unused) {
    this(invoiceService);
  }

  public record AppInvoiceItemReq(long allocationId, BigDecimal amount) {}

  public record AppInvoiceApplicationReq(
      String applicationNo, Long customerId, String invoiceType, String title,
      BigDecimal requestedAmount, List<AppInvoiceItemReq> items) {}

  @PostMapping("/applications")
  public ResponseEntity<Map<String, Object>> applyInvoice(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody AppInvoiceApplicationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    long customerId = actor.userId();
    String appNo = (req.applicationNo() != null && !req.applicationNo().isBlank())
        ? req.applicationNo().trim() : "INVAPP-" + System.currentTimeMillis();
    BigDecimal amount = req.requestedAmount();
    if (amount == null && req.items() != null) {
      amount = req.items().stream()
          .map(AppInvoiceItemReq::amount)
          .filter(Objects::nonNull)
          .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    BigDecimal resolvedAmount = amount != null ? amount : BigDecimal.ZERO;
    try {
      long appId = invoiceService.createApplication(
          tenantId, appNo, customerId, req.invoiceType(), req.title(), resolvedAmount);
      return ResponseEntity.ok(Map.of(
          "code", "0", "message", "success", "traceId", tid,
          "data", Map.of("applicationId", appId, "applicationNo", appNo, "status", "SUBMITTED")));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INVOICE_UNAVAILABLE", "message", "App invoice apply unavailable", "traceId", tid));
    }
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMyInvoices(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      List<Map<String, Object>> items = invoiceService
          .listCustomerInvoices(actor.tenantId(), actor.userId()).stream()
          .map(r -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("invoiceId", ((Number) col(r, "id")).longValue());
            row.put("invoiceNo", col(r, "invoice_no"));
            row.put("applicationId", ((Number) col(r, "application_id")).longValue());
            row.put("invoiceType", col(r, "invoice_type"));
            row.put("blueOrRed", col(r, "blue_or_red"));
            row.put("amount", col(r, "amount"));
            row.put("taxAmount", col(r, "tax_amount"));
            row.put("status", col(r, "status"));
            return row;
          })
          .toList();
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INVOICE_UNAVAILABLE", "message", "App invoice list unavailable", "traceId", tid));
    }
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
