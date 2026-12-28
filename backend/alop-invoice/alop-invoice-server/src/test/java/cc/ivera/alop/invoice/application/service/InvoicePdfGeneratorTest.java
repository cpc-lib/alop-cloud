package cc.ivera.alop.invoice.application.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoicePdfGeneratorTest {

  @Test
  void generatesCompliantPdf14ForBlueAndRedFlushedInvoices() {
    byte[] blue = InvoicePdfGenerator.generate(new InvoicePdfGenerator.InvoicePdfData(
        992001L,
        "INV-2026-DEMO-01",
        "INVAPP-2026-DEMO-01",
        1001L,
        "星辰科技有限公司",
        "VAT_SPECIAL",
        "BLUE",
        "ISSUED",
        "MOCK_NUONUO",
        new BigDecimal("6000.00"),
        new BigDecimal("495.41"),
        LocalDateTime.of(2026, 12, 28, 10, 30, 0),
        List.of(new InvoicePdfGenerator.PdfLineItem(
            "不动产经营租赁及配套服务费",
            new BigDecimal("0.09"),
            new BigDecimal("6000.00"),
            new BigDecimal("495.41")))));

    String text = new String(blue, StandardCharsets.ISO_8859_1);
    assertTrue(text.startsWith("%PDF-1.4\n"), "Must start with %PDF-1.4 header");
    assertTrue(text.contains("/BaseFont /STSong-Light"), "Must declare CJK Type0 font");
    assertTrue(text.contains("/Encoding /UniGB-UCS2-H"), "Must declare UniGB-UCS2-H encoding");
    assertTrue(text.contains("(INV-2026-DEMO-01)"), "Must embed invoice number");
    assertTrue(text.contains("(CNY 6000.00)"), "Must embed total amount");
    assertTrue(text.contains("xref\n0 9\n"), "Must contain valid 9-entry xref table");
    assertTrue(text.contains("startxref\n"), "Must contain startxref");
    assertTrue(text.trim().endsWith("%%EOF"), "Must end with %%EOF");

    byte[] red = InvoicePdfGenerator.generate(new InvoicePdfGenerator.InvoicePdfData(
        992002L,
        "INV-2026-RED-01",
        "INVAPP-2026-RED-01",
        1001L,
        "Acme Demo Corp",
        "VAT_NORMAL",
        "BLUE",
        "RED_FLUSHED",
        "MOCK_NUONUO",
        new BigDecimal("1060.00"),
        new BigDecimal("60.00"),
        LocalDateTime.of(2026, 12, 28, 11, 0, 0),
        List.of()));
    String redText = new String(red, StandardCharsets.ISO_8859_1);
    assertTrue(redText.contains("RED FLUSHED / VOID"), "Red-flushed invoice must include void watermark");
  }
}
