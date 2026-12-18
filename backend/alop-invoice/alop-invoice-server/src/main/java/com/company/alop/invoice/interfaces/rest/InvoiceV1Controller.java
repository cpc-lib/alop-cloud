package com.company.alop.invoice.interfaces.rest;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.invoice.application.service.InvoiceService;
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
@DataScope(resourceType = "INVOICE")
@RequestMapping("/api/admin/v1")
public class InvoiceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final InvoiceService service;

  public InvoiceV1Controller(InvoiceService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record ApplyInvoiceReq(
      String applicationNo, long customerId, String invoiceType, String title, BigDecimal requestedAmount) {}

  public record SubmitApplicationReq(Integer version) {}

  public record EmailDeliveryReq(
      List<InvoiceService.EmailRecipientCmd> recipients, Boolean attachPdf, Boolean attachOfd,
      String templateCode, Long parentInstructionId) {}

  @RequirePermission("invoice:apply")
  @PostMapping({"/invoices/applications", "/invoice-applications"})
  public ResponseEntity<Map<String, Object>> apply(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ApplyInvoiceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("applicationId",
        service.createApplication(actor.tenantId(), req.applicationNo(), req.customerId(),
            req.invoiceType(), req.title(), req.requestedAmount())));
  }

  @RequirePermission("invoice:apply")
  @PostMapping("/invoice-applications/{applicationId}/submit")
  public ResponseEntity<Map<String, Object>> submit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("applicationId") long applicationId,
      @RequestBody(required = false) SubmitApplicationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Integer version = req != null ? req.version() : null;
    return execute(traceId, () -> service.submitApplication(actor.tenantId(), applicationId, actor.userId(), version));
  }

  @RequirePermission("invoice:red-flush")
  @PostMapping("/invoices/{invoiceId}/red-flush")
  public ResponseEntity<Map<String, Object>> redFlush(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestParam("redInvoiceNo") String redInvoiceNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("redInvoiceId",
        service.redFlushInvoice(actor.tenantId(), invoiceId, version, redInvoiceNo)));
  }

  @RequirePermission("invoice:email:send")
  @PostMapping("/invoices/{invoiceId}/email-deliveries")
  public ResponseEntity<Map<String, Object>> sendEmailDelivery(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestBody EmailDeliveryReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createEmailDelivery(
        actor.tenantId(), invoiceId, req.recipients(), req.templateCode(),
        req.parentInstructionId(), actor.userId()));
  }

  @RequirePermission("invoice:email:view-history")
  @GetMapping("/invoices/{invoiceId}/email-deliveries")
  public ResponseEntity<Map<String, Object>> listEmailDeliveries(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> Map.of("items", service.listEmailDeliveries(actor.tenantId(), invoiceId)));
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
          .body(Map.of("code", "INVOICE_UNAVAILABLE", "message", "Invoice dependency unavailable", "traceId", tid));
    }
  }
}
