package cc.ivera.alop.agreement.interfaces.sale;

import cc.ivera.alop.agreement.application.sale.SalePresaleService;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.sql.SQLException;
import java.util.List;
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
  public ResponseEntity<ApiEnvelope<List<SalePresaleService.AppSaleProgressView>>> listMyProgress(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      List<SalePresaleService.AppSaleProgressView> items =
          service.listCustomerSaleProgress(actor.tenantId(), actor.userId());
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("SALE_UNAVAILABLE", "Sale progress unavailable", tid));
    }
  }
}
