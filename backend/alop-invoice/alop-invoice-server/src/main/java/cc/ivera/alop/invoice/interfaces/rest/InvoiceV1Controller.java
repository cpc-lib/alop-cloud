package cc.ivera.alop.invoice.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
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

  public record ApplyInvoiceItemReq(long allocationId, BigDecimal amount) {}

  public record ApplyInvoiceReq(
      String applicationNo, long customerId, String invoiceType, String title,
      BigDecimal requestedAmount, List<ApplyInvoiceItemReq> items) {}

  public record SubmitApplicationReq(Integer version) {}

  public record IssueBlueInvoiceReq(
      Integer version, String invoiceNo, String provider, BigDecimal taxRate) {}

  public record SyncNuonuoFilesReq(
      String providerSerialNo, String pdfUrl, String ofdUrl, String xmlUrl, String imgUrls) {}

  public record EmailDeliveryReq(
      List<InvoiceService.EmailRecipientCmd> recipients, Boolean attachPdf, Boolean attachOfd,
      String templateCode, Long parentInstructionId) {}

  public record ApplicationIdResponse(long applicationId) {}
  public record ApplicationListResponse(List<InvoiceService.InvoiceApplicationSummary> items) {}
  public record InvoiceListResponse(List<InvoiceService.InvoiceSummary> items) {}
  public record RedInvoiceIdResponse(long redInvoiceId) {}
  public record EmailDeliveryListResponse(List<InvoiceService.DeliveryInstructionView> items) {}

  @RequirePermission("invoice:apply")
  @GetMapping("/invoice-applications")
  public ResponseEntity<ApiEnvelope<ApplicationListResponse>> listApplications(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ApplicationListResponse(
        service.listApplications(actor.tenantId(), status, limit)));
  }

  @RequirePermission("invoice:apply")
  @GetMapping("/invoices")
  public ResponseEntity<ApiEnvelope<InvoiceListResponse>> listInvoices(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "50") int limit,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new InvoiceListResponse(
        service.listInvoices(actor.tenantId(), status, limit)));
  }

  @RequirePermission("invoice:apply")
  @PostMapping({"/invoices/applications", "/invoice-applications"})
  public ResponseEntity<ApiEnvelope<ApplicationIdResponse>> apply(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ApplyInvoiceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    List<InvoiceService.ApplicationItemCmd> items = req.items() == null
        ? List.of()
        : req.items().stream()
            .filter(Objects::nonNull)
            .map(i -> new InvoiceService.ApplicationItemCmd(i.allocationId(), i.amount()))
            .toList();
    return execute(traceId, () -> new ApplicationIdResponse(
        service.createApplicationWithItems(
            actor.tenantId(), req.applicationNo(), req.customerId(),
            req.invoiceType(), req.title(), req.requestedAmount(), actor.userId(), items)));
  }

  @RequirePermission("invoice:apply")
  @PostMapping("/invoice-applications/{applicationId}/submit")
  public ResponseEntity<ApiEnvelope<InvoiceService.SubmitApplicationResult>> submit(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("applicationId") long applicationId,
      @RequestBody(required = false) SubmitApplicationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Integer version = req != null ? req.version() : null;
    return execute(traceId, () -> service.submitApplication(actor.tenantId(), applicationId, actor.userId(), version));
  }

  @RequirePermission("invoice:apply")
  @PostMapping("/invoice-applications/{applicationId}/issue")
  public ResponseEntity<ApiEnvelope<InvoiceService.IssuedBlueInvoiceResult>> issueBlueInvoice(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("applicationId") long applicationId,
      @RequestBody(required = false) IssueBlueInvoiceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Integer version = req != null ? req.version() : null;
    String invoiceNo = req != null ? req.invoiceNo() : null;
    String provider = req != null ? req.provider() : null;
    BigDecimal taxRate = req != null ? req.taxRate() : null;
    return execute(traceId, () -> service.issueBlueInvoiceFromApplication(
        actor.tenantId(), applicationId, version, invoiceNo, provider, taxRate, actor.userId()));
  }

  @RequirePermission("invoice:apply")
  @GetMapping("/invoices/{invoiceId}/download-url")
  public ResponseEntity<ApiEnvelope<InvoiceService.InvoiceFileLinksView>> getInvoiceDownloadUrl(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.getInvoiceDownloadLinksForAdmin(actor.tenantId(), invoiceId));
  }

  @RequirePermission("invoice:apply")
  @PostMapping("/invoices/{invoiceId}/sync-nuonuo-files")
  public ResponseEntity<ApiEnvelope<InvoiceService.InvoiceFileLinksView>> syncNuonuoFiles(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestBody(required = false) SyncNuonuoFilesReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String serial = req != null ? req.providerSerialNo() : null;
    String pdfUrl = req != null ? req.pdfUrl() : null;
    String ofdUrl = req != null ? req.ofdUrl() : null;
    String xmlUrl = req != null ? req.xmlUrl() : null;
    String imgUrls = req != null ? req.imgUrls() : null;
    return execute(traceId, () -> service.syncNuonuoFileUrls(
        actor.tenantId(), invoiceId, serial, pdfUrl, ofdUrl, xmlUrl, imgUrls));
  }

  @RequirePermission("invoice:apply")
  @GetMapping(value = "/invoices/{invoiceId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
  public ResponseEntity<byte[]> downloadInvoicePdf(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId) {
    try {
      InvoiceService.InvoicePdfDocument doc = service.renderInvoicePdfForAdmin(actor.tenantId(), invoiceId);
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

  @RequirePermission("invoice:red-flush")
  @PostMapping("/invoices/{invoiceId}/red-flush")
  public ResponseEntity<ApiEnvelope<RedInvoiceIdResponse>> redFlush(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestParam("redInvoiceNo") String redInvoiceNo,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new RedInvoiceIdResponse(
        service.redFlushInvoice(actor.tenantId(), invoiceId, version, redInvoiceNo)));
  }

  @RequirePermission("invoice:email:send")
  @PostMapping("/invoices/{invoiceId}/email-deliveries")
  public ResponseEntity<ApiEnvelope<InvoiceService.DeliveryInstructionView>> sendEmailDelivery(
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
  public ResponseEntity<ApiEnvelope<EmailDeliveryListResponse>> listEmailDeliveries(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("invoiceId") long invoiceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new EmailDeliveryListResponse(service.listEmailDeliveries(actor.tenantId(), invoiceId)));
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST)
          .body(ApiEnvelope.error("INVOICE_BAD_REQUEST", ex.getMessage(), tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("INVOICE_UNAVAILABLE", "Invoice dependency unavailable", tid));
    }
  }
}
