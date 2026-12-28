package cc.ivera.alop.invoice.application.service;

import java.math.BigDecimal;

/**
 * Anticorruption port for external tax/e-invoice provider status reconciliation and official file URL retrieval.
 * Unconfigured adapters must return {@code UNKNOWN} rather than fabricating {@code ISSUED}/{@code SUCCEEDED}.
 */
public interface InvoiceProviderQueryPort {

  record InvoiceQueryOutcome(
      String status,
      String invoiceNo,
      String provider,
      String providerInvoiceId,
      BigDecimal amount,
      BigDecimal taxAmount,
      String pdfUrl,
      String ofdUrl,
      String xmlUrl,
      String imgUrls) {

    public InvoiceQueryOutcome(
        String status,
        String invoiceNo,
        String provider,
        String providerInvoiceId,
        BigDecimal amount,
        BigDecimal taxAmount) {
      this(status, invoiceNo, provider, providerInvoiceId, amount, taxAmount, null, null, null, null);
    }

    public static InvoiceQueryOutcome unknown() {
      return new InvoiceQueryOutcome("UNKNOWN", null, null, null, null, null, null, null, null, null);
    }

    public boolean hasOfficialPdfUrl() {
      return pdfUrl != null && !pdfUrl.isBlank();
    }
  }

  InvoiceQueryOutcome queryInvoiceIssue(long tenantId, String providerRequestNo);

  InvoiceQueryOutcome queryRedFlush(long tenantId, String providerRequestNo);

  static InvoiceProviderQueryPort unknownOnly() {
    return new InvoiceProviderQueryPort() {
      @Override
      public InvoiceQueryOutcome queryInvoiceIssue(long tenantId, String providerRequestNo) {
        return InvoiceQueryOutcome.unknown();
      }

      @Override
      public InvoiceQueryOutcome queryRedFlush(long tenantId, String providerRequestNo) {
        return InvoiceQueryOutcome.unknown();
      }
    };
  }
}
