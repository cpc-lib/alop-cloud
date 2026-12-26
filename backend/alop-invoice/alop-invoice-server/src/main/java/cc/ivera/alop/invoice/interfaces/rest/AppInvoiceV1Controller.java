package cc.ivera.alop.invoice.interfaces.rest;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.sql.SQLException;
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

  public record ApplicationCreatedResponse(long applicationId, String applicationNo, String status) {}
  public record CustomerInvoiceItem(
      long invoiceId, String invoiceNo, long applicationId, String invoiceType,
      String blueOrRed, Object amount, Object taxAmount, String status) {}

  @PostMapping("/applications")
  public ResponseEntity<ApiEnvelope<ApplicationCreatedResponse>> applyInvoice(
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
      return ResponseEntity.ok(ApiEnvelope.ok(
          new ApplicationCreatedResponse(appId, appNo, "SUBMITTED"), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "App invoice apply unavailable", tid));
    }
  }

  @GetMapping("/me")
  public ResponseEntity<ApiEnvelope<List<CustomerInvoiceItem>>> listMyInvoices(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      List<CustomerInvoiceItem> items = invoiceService
          .listCustomerInvoices(actor.tenantId(), actor.userId()).stream()
          .map(r -> new CustomerInvoiceItem(
              ((Number) col(r, "id")).longValue(),
              (String) col(r, "invoice_no"),
              ((Number) col(r, "application_id")).longValue(),
              (String) col(r, "invoice_type"),
              (String) col(r, "blue_or_red"),
              col(r, "amount"),
              col(r, "tax_amount"),
              (String) col(r, "status")))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "App invoice list unavailable", tid));
    }
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
