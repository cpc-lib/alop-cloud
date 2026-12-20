package com.company.alop.agreement.interfaces.sale;

import com.company.alop.agreement.application.sale.SalePresaleService;
import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer-facing app-portal presale progress endpoint ({@code GET /api/app/v1/sales/progress}).
 * Always scopes rows strictly to {@code actor.tenantId()} and {@code actor.userId()}, ignoring
 * any caller-supplied {@code customerId}.
 */
@RestController
@RequestMapping("/api/app/v1/sales")
public class AppSalesV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final SalePresaleService service;

  public AppSalesV1Controller(SalePresaleService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @GetMapping("/progress")
  public ResponseEntity<Map<String, Object>> listMyProgress(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      List<SalePresaleService.AppSaleProgressView> items =
          service.listCustomerSaleProgress(actor.tenantId(), actor.userId());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", "0");
      body.put("message", "success");
      body.put("traceId", tid);
      body.put("data", items);
      return ResponseEntity.ok(body);
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "SALE_UNAVAILABLE", "message", "Sale progress unavailable", "traceId", tid));
    }
  }
}
