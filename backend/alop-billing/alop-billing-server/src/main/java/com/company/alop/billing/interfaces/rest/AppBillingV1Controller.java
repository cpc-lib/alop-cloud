package com.company.alop.billing.interfaces.rest;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.tenant.TenantContext;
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
  private final DataSource dataSource;

  public AppBillingV1Controller(BillingService billingService, DataSource dataSource) {
    this.billingService = Objects.requireNonNull(billingService, "billingService must not be null");
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @GetMapping("/me")
  public ResponseEntity<Map<String, Object>> listMyBills(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestParam(value = "status", required = false) String status,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    StringBuilder sql = new StringBuilder(
        "SELECT id, bill_no, agreement_id, customer_id, payable_amount, due_date, status, version "
            + "FROM bill WHERE tenant_id = ?");
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
    }
    sql.append(" ORDER BY id DESC LIMIT 50");
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      ps.setLong(1, tenantId);
      if (status != null && !status.isBlank()) {
        ps.setString(2, status.trim());
      }
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("billId", rs.getLong("id"));
          row.put("billNo", rs.getString("bill_no"));
          row.put("agreementId", rs.getLong("agreement_id"));
          row.put("customerId", rs.getLong("customer_id"));
          row.put("payableAmount", rs.getBigDecimal("payable_amount"));
          row.put("dueDate", rs.getDate("due_date").toLocalDate());
          row.put("status", rs.getString("status"));
          row.put("version", rs.getInt("version"));
          items.add(row);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "BILLING_UNAVAILABLE", "message", "App bill list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/{billId}")
  public ResponseEntity<Map<String, Object>> getMyBill(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("billId") long billId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try {
      BillingService.BillRecord bill = billingService.findBill(tenantId, billId).orElse(null);
      if (bill == null) {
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
}
