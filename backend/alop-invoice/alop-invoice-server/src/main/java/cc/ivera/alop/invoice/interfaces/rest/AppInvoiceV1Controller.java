package cc.ivera.alop.invoice.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
  public record CustomerInvoiceApplicationItem(
      long applicationId, String applicationNo, String invoiceType, String title,
      BigDecimal requestedAmount, String status, LocalDateTime submittedAt) {}
  public record CustomerInvoiceItem(
      long invoiceId, String invoiceNo, long applicationId, String invoiceType,
      String blueOrRed, BigDecimal amount, BigDecimal taxAmount, String status,
      String pdfUrl, String ofdUrl, String xmlUrl) {}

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
    List<InvoiceService.ApplicationItemCmd> itemCmds = req.items() == null
        ? List.of()
        : req.items().stream()
            .filter(Objects::nonNull)
            .map(i -> new InvoiceService.ApplicationItemCmd(i.allocationId(), i.amount()))
            .toList();
    try {
      long appId = invoiceService.createApplicationWithItems(
          tenantId, appNo, customerId, req.invoiceType(), req.title(), resolvedAmount, customerId, itemCmds);
      return ResponseEntity.ok(ApiEnvelope.ok(
          new ApplicationCreatedResponse(appId, appNo, "SUBMITTED"), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST)
          .body(ApiEnvelope.error("INVOICE_BAD_REQUEST", ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "App invoice apply unavailable", tid));
    }
  }

  @GetMapping("/applications/me")
  public ResponseEntity<ApiEnvelope<List<CustomerInvoiceApplicationItem>>> listMyApplications(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      List<CustomerInvoiceApplicationItem> items = invoiceService
          .listCustomerApplications(actor.tenantId(), actor.userId(), 50).stream()
          .map(a -> new CustomerInvoiceApplicationItem(
              a.id(),
              a.applicationNo(),
              a.invoiceType(),
              a.title(),
              a.requestedAmount(),
              a.status(),
              a.submittedAt()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "App invoice applications unavailable", tid));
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
              r.id(),
              r.invoiceNo(),
              r.applicationId(),
              r.invoiceType(),
              r.blueOrRed(),
              r.amount(),
              r.taxAmount(),
              r.status(),
              r.pdfUrl(),
              r.ofdUrl(),
              r.xmlUrl()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "App invoice list unavailable", tid));
    }
  }

  @GetMapping("/{invoiceId}/download-url")
  public ResponseEntity<ApiEnvelope<InvoiceService.InvoiceFileLinksView>> getMyInvoiceDownloadUrl(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try {
      InvoiceService.InvoiceFileLinksView links =
          invoiceService.getInvoiceDownloadLinksForCustomer(actor.tenantId(), actor.userId(), invoiceId);
      return ResponseEntity.ok(ApiEnvelope.ok(links, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "App invoice download url unavailable", tid));
    }
  }

  @GetMapping(value = "/{invoiceId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
  public ResponseEntity<byte[]> downloadMyInvoicePdf(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId) {
    try {
      InvoiceService.InvoicePdfDocument doc =
          invoiceService.renderInvoicePdfForCustomer(actor.tenantId(), actor.userId(), invoiceId);
      HttpHeaders headers = new HttpHeaders();
      headers.setContentType(MediaType.APPLICATION_PDF);
      headers.setContentDisposition(ContentDisposition.attachment().filename(doc.filename()).build());
      headers.setCacheControl("no-store");
      if (doc.source() != null) {
        headers.set("X-Invoice-Pdf-Source", doc.source());
      }
      if (doc.officialPdfUrl() != null && !doc.officialPdfUrl().isBlank()) {
        headers.set("X-Nuonuo-Pdf-Url", doc.officialPdfUrl());
      }
      return new ResponseEntity<>(doc.content(), headers, HttpStatus.OK);
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus())).build();
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
