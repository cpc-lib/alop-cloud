package com.company.alop.invoice.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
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
  private final DataSource dataSource;

  public AppInvoiceV1Controller(InvoiceService invoiceService, DataSource dataSource) {
    this.invoiceService = Objects.requireNonNull(invoiceService, "invoiceService must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  public record AppInvoiceItemReq(long allocationId, BigDecimal amount) {}

  public record AppInvoiceApplicationReq(
      String applicationNo, Long customerId, String invoiceType, String title,
      BigDecimal requestedAmount, List<AppInvoiceItemReq> items) {}

  @PostMapping("/applications")
  public ResponseEntity<Map<String, Object>> applyInvoice(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestBody AppInvoiceApplicationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    long customerId = req.customerId() != null ? req.customerId() : (actor != null ? actor.userId() : 0L);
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
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, invoice_no, application_id, invoice_type, blue_or_red, amount, tax_amount, status, issued_at "
                 + "FROM invoice WHERE tenant_id = ? ORDER BY id DESC LIMIT 50")) {
      ps.setLong(1, tenantId);
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("invoiceId", rs.getLong("id"));
          row.put("invoiceNo", rs.getString("invoice_no"));
          row.put("applicationId", rs.getLong("application_id"));
          row.put("invoiceType", rs.getString("invoice_type"));
          row.put("blueOrRed", rs.getString("blue_or_red"));
          row.put("amount", rs.getBigDecimal("amount"));
          row.put("taxAmount", rs.getBigDecimal("tax_amount"));
          row.put("status", rs.getString("status"));
          items.add(row);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INVOICE_UNAVAILABLE", "message", "App invoice list unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
