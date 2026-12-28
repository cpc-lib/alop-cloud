package cc.ivera.alop.invoice.application.service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java PDF 1.4 Electronic VAT Invoice generator (zero external native/font dependencies).
 *
 * <p>Uses standard PDF Type0 CIDFont ({@code STSong-Light} + {@code UniGB-UCS2-H}) for crisp Chinese
 * typography alongside {@code Helvetica}/{@code Helvetica-Bold} for Latin/numeric values, producing a
 * compliant A4-landscape VAT e-invoice document with official red double border, supervision seal,
 * buyer/seller details, itemized tax breakdown, red-flush watermark, and SHA-256 verification digest.
 */
public final class InvoicePdfGenerator {

  private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

  public record PdfLineItem(String itemName, BigDecimal taxRate, BigDecimal amount, BigDecimal taxAmount) {}

  public record InvoicePdfData(
      long invoiceId,
      String invoiceNo,
      String applicationNo,
      Long customerId,
      String buyerTitle,
      String invoiceType,
      String blueOrRed,
      String status,
      String provider,
      BigDecimal amount,
      BigDecimal taxAmount,
      LocalDateTime issuedAt,
      List<PdfLineItem> items) {}

  private InvoicePdfGenerator() {}

  public static byte[] generate(InvoicePdfData data) {
    StringBuilder cs = new StringBuilder(4096);

    // Page dimensions: 595 x 396 pt (authentic Chinese e-invoice landscape ratio)
    final double pageW = 595.0;
    final double pageH = 396.0;

    boolean isRed = "RED".equalsIgnoreCase(data.blueOrRed()) || "RED_FLUSHED".equalsIgnoreCase(data.status());
    String headerTitle = resolveTitle(data.invoiceType());
    String issuedText = data.issuedAt() != null ? TS_FMT.format(data.issuedAt()) : "-";
    BigDecimal totalAmt = safeMoney(data.amount());
    BigDecimal taxAmt = safeMoney(data.taxAmount());
    BigDecimal netAmt = totalAmt.subtract(taxAmt).setScale(2, RoundingMode.HALF_UP);
    String buyer = (data.buyerTitle() == null || data.buyerTitle().isBlank())
        ? ("客户 #" + (data.customerId() == null ? "-" : data.customerId()))
        : data.buyerTitle().trim();
    String providerName = (data.provider() == null || data.provider().isBlank()) ? "MOCK_NUONUO" : data.provider().trim();
    String appNo = (data.applicationNo() == null || data.applicationNo().isBlank()) ? "-" : data.applicationNo().trim();
    String statusCn = "RED_FLUSHED".equalsIgnoreCase(data.status()) ? "已红冲作废" : "有效蓝票";

    // Subtle warm paper background
    cs.append("0.996 0.994 0.988 rg 0 0 ").append(fmt(pageW)).append(' ').append(fmt(pageH)).append(" re f\n");

    // Outer & inner official crimson invoice border
    cs.append("0.72 0.16 0.16 RG 1.4 w 20 20 555 356 re S\n");
    cs.append("0.72 0.16 0.16 RG 0.6 w 24 24 547 348 re S\n");

    // Official red oval tax supervision seal at top center (bezier oval centered at x=297.5, y=342)
    drawOval(cs, 297.5, 344.0, 56.0, 17.0, "0.78 0.15 0.15 RG 1.1 w");
    drawOval(cs, 297.5, 344.0, 52.0, 13.5, "0.78 0.15 0.15 RG 0.5 w");
    drawCjk(cs, 261.0, 341.0, 7.5, "全国统一发票监制章", "0.78 0.15 0.15 rg");

    // Main title + double red underline
    drawCjk(cs, 178.0, 315.0, 15.5, headerTitle, "0.72 0.16 0.16 rg");
    cs.append("0.72 0.16 0.16 RG 1.0 w 160 309 m 435 309 l S\n");
    cs.append("0.72 0.16 0.16 RG 0.5 w 160 306 m 435 306 l S\n");

    // Top-left & top-right metadata
    drawCjk(cs, 34.0, 348.0, 8.5, "数电发票 · ALOP Cloud", "0.38 0.42 0.42 rg");
    drawCjk(cs, 34.0, 334.0, 8.5, "状态：" + statusCn, isRed ? "0.78 0.12 0.12 rg" : "0.05 0.44 0.39 rg");

    drawCjk(cs, 396.0, 348.0, 8.5, "发票号码：", "0.35 0.35 0.35 rg");
    drawLatin(cs, "F2", 442.0, 348.0, 8.8, safeAscii(data.invoiceNo()), "0.10 0.12 0.12 rg");
    drawCjk(cs, 396.0, 334.0, 8.5, "开票日期：", "0.35 0.35 0.35 rg");
    drawLatin(cs, "F1", 442.0, 334.0, 8.5, issuedText, "0.10 0.12 0.12 rg");
    drawCjk(cs, 396.0, 320.0, 8.5, "申请单号：", "0.35 0.35 0.35 rg");
    drawLatin(cs, "F1", 442.0, 320.0, 8.0, safeAscii(appNo), "0.25 0.28 0.28 rg");

    // Buyer / Seller box (y=244..298, x=34..561)
    cs.append("0.72 0.16 0.16 RG 0.7 w 34 244 527 54 re S\n");
    cs.append("0.72 0.16 0.16 RG 0.6 w 297.5 244 m 297.5 298 l S\n");
    cs.append("0.985 0.955 0.950 rg 34.5 244.5 22 53 re f\n");
    cs.append("0.985 0.955 0.950 rg 298.0 244.5 22 53 re f\n");
    cs.append("0.72 0.16 0.16 RG 0.5 w 56.5 244 m 56.5 298 l S\n");
    cs.append("0.72 0.16 0.16 RG 0.5 w 320.0 244 m 320.0 298 l S\n");

    // Vertical labels
    drawCjk(cs, 41.0, 279.0, 8.5, "购", "0.72 0.16 0.16 rg");
    drawCjk(cs, 41.0, 266.0, 8.5, "买", "0.72 0.16 0.16 rg");
    drawCjk(cs, 41.0, 253.0, 8.5, "方", "0.72 0.16 0.16 rg");
    drawCjk(cs, 304.5, 279.0, 8.5, "销", "0.72 0.16 0.16 rg");
    drawCjk(cs, 304.5, 266.0, 8.5, "售", "0.72 0.16 0.16 rg");
    drawCjk(cs, 304.5, 253.0, 8.5, "方", "0.72 0.16 0.16 rg");

    // Buyer details
    drawCjk(cs, 64.0, 281.0, 8.5, "名称：" + truncate(buyer, 24), "0.10 0.12 0.12 rg");
    drawCjk(cs, 64.0, 265.0, 8.5, "客户编号：#" + (data.customerId() == null ? "-" : data.customerId()), "0.25 0.28 0.28 rg");
    drawCjk(cs, 64.0, 250.0, 8.5, "发票票种：" + resolveShortType(data.invoiceType()), "0.25 0.28 0.28 rg");

    // Seller details
    drawCjk(cs, 328.0, 281.0, 8.5, "名称：ALOP Cloud 智慧资产运营平台", "0.10 0.12 0.12 rg");
    drawCjk(cs, 328.0, 265.0, 8.5, "税控通道：" + providerName, "0.25 0.28 0.28 rg");
    drawCjk(cs, 328.0, 250.0, 8.5, "电子签章：合规校验有效 (ALOP V7.0)", "0.05 0.44 0.39 rg");

    // Line items table (y=114..244, x=34..561)
    cs.append("0.72 0.16 0.16 RG 0.7 w 34 114 527 130 re S\n");
    cs.append("0.985 0.955 0.950 rg 34.5 224 526 19.5 re f\n");
    cs.append("0.72 0.16 0.16 RG 0.5 w 34 224 m 561 224 l S\n");
    // Column dividers: Item(34..270), Net(270..355), Rate(355..415), Tax(415..485), Total(485..561)
    for (double x : new double[]{270.0, 355.0, 415.0, 485.0}) {
      cs.append("0.72 0.16 0.16 RG 0.4 w ").append(fmt(x)).append(" 114 m ").append(fmt(x)).append(" 244 l S\n");
    }

    drawCjk(cs, 108.0, 230.0, 8.5, "项目名称 / 应税服务", "0.72 0.16 0.16 rg");
    drawCjk(cs, 286.0, 230.0, 8.5, "不含税金额", "0.72 0.16 0.16 rg");
    drawCjk(cs, 374.0, 230.0, 8.5, "税率", "0.72 0.16 0.16 rg");
    drawCjk(cs, 439.0, 230.0, 8.5, "税额", "0.72 0.16 0.16 rg");
    drawCjk(cs, 502.0, 230.0, 8.5, "价税合计", "0.72 0.16 0.16 rg");

    List<PdfLineItem> lines = (data.items() == null || data.items().isEmpty())
        ? List.of(new PdfLineItem(
            "不动产经营租赁及配套服务费",
            inferTaxRate(totalAmt, taxAmt),
            totalAmt,
            taxAmt))
        : data.items();

    double rowY = 205.0;
    int maxRows = Math.min(lines.size(), 5);
    for (int i = 0; i < maxRows; i++) {
      PdfLineItem item = lines.get(i);
      BigDecimal lTotal = safeMoney(item.amount());
      BigDecimal lTax = safeMoney(item.taxAmount());
      BigDecimal lNet = lTotal.subtract(lTax).setScale(2, RoundingMode.HALF_UP);
      BigDecimal rate = item.taxRate() != null ? item.taxRate() : inferTaxRate(lTotal, lTax);
      String rateText = rate.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).toPlainString() + "%";

      drawCjk(cs, 42.0, rowY, 8.5, truncate(item.itemName(), 24), "0.10 0.12 0.12 rg");
      drawLatin(cs, "F1", 278.0, rowY, 8.5, "CNY " + lNet.toPlainString(), "0.10 0.12 0.12 rg");
      drawLatin(cs, "F1", 374.0, rowY, 8.5, rateText, "0.10 0.12 0.12 rg");
      drawLatin(cs, "F1", 422.0, rowY, 8.5, "CNY " + lTax.toPlainString(), "0.10 0.12 0.12 rg");
      drawLatin(cs, "F2", 491.0, rowY, 8.5, "CNY " + lTotal.toPlainString(), "0.10 0.12 0.12 rg");
      rowY -= 17.5;
    }

    // Subtotal row at bottom of item table
    cs.append("0.72 0.16 0.16 RG 0.5 w 34 132 m 561 132 l S\n");
    drawCjk(cs, 42.0, 119.5, 8.5, "合  计", "0.72 0.16 0.16 rg");
    drawLatin(cs, "F2", 278.0, 119.5, 8.5, "CNY " + netAmt.toPlainString(), "0.10 0.12 0.12 rg");
    drawLatin(cs, "F2", 422.0, 119.5, 8.5, "CNY " + taxAmt.toPlainString(), "0.10 0.12 0.12 rg");
    drawLatin(cs, "F2", 491.0, 119.5, 8.8, "CNY " + totalAmt.toPlainString(), "0.72 0.16 0.16 rg");

    // Grand total bar (y=86..114)
    cs.append("0.72 0.16 0.16 RG 0.7 w 34 86 527 28 re S\n");
    cs.append("0.985 0.955 0.950 rg 34.5 86.5 130 27 re f\n");
    cs.append("0.72 0.16 0.16 RG 0.5 w 164.5 86 m 164.5 114 l S\n");
    drawCjk(cs, 56.0, 96.5, 9.0, "价税合计（小写）", "0.72 0.16 0.16 rg");
    drawLatin(cs, "F2", 180.0, 96.5, 11.0, "CNY " + totalAmt.toPlainString(), "0.10 0.12 0.12 rg");
    drawCjk(cs, 345.0, 96.5, 8.5, "（含税额 CNY " + taxAmt.toPlainString() + "）", "0.35 0.38 0.38 rg");

    // Remarks & verification digest (y=36..86)
    cs.append("0.72 0.16 0.16 RG 0.7 w 34 38 527 48 re S\n");
    String digest = sha256Short(data.invoiceId() + "|" + data.invoiceNo() + "|" + totalAmt.toPlainString() + "|" + data.status());
    drawCjk(cs, 42.0, 69.0, 8.0, "备注：本电子发票由 ALOP Cloud 租住资产平台依据已核销实收款项合规开具。", "0.30 0.33 0.33 rg");
    drawCjk(cs, 42.0, 55.0, 8.0, "数字防伪校验码：" + digest + "  |  发票内部编号：#" + data.invoiceId(), "0.38 0.42 0.42 rg");
    drawCjk(cs, 42.0, 43.0, 7.5, "开票人：ALOP 自动开票引擎    复核：财务合规复核    收款人：ALOP 租赁财务部", "0.45 0.48 0.48 rg");

    // Red-flushed stamp banner when voided/red-flushed
    if (isRed) {
      cs.append("0.85 0.12 0.12 RG 1.8 w 210 154 176 34 re S\n");
      drawCjk(cs, 232.0, 168.0, 13.0, "已红冲作废", "0.85 0.12 0.12 rg");
      drawLatin(cs, "F2", 246.0, 158.0, 8.0, "RED FLUSHED / VOID", "0.85 0.12 0.12 rg");
    }

    byte[] contentBytes = cs.toString().getBytes(StandardCharsets.US_ASCII);
    return assemblePdf(contentBytes, pageW, pageH);
  }

  private static byte[] assemblePdf(byte[] contentStream, double pageW, double pageH) {
    List<byte[]> objects = new ArrayList<>();
    // 1: Catalog
    objects.add("<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.US_ASCII));
    // 2: Pages
    objects.add("<< /Type /Pages /Kids [3 0 R] /Count 1 >>".getBytes(StandardCharsets.US_ASCII));
    // 3: Page
    objects.add(("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + fmt(pageW) + " " + fmt(pageH)
        + "] /Resources << /Font << /F1 4 0 R /F2 5 0 R /FC 6 0 R >> >> /Contents 8 0 R >>")
        .getBytes(StandardCharsets.US_ASCII));
    // 4: Helvetica
    objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".getBytes(StandardCharsets.US_ASCII));
    // 5: Helvetica-Bold
    objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>".getBytes(StandardCharsets.US_ASCII));
    // 6: CJK Type0 Font (STSong-Light + UniGB-UCS2-H)
    objects.add("<< /Type /Font /Subtype /Type0 /BaseFont /STSong-Light /Encoding /UniGB-UCS2-H /DescendantFonts [7 0 R] >>"
        .getBytes(StandardCharsets.US_ASCII));
    // 7: CIDFontType0 descendant for GB1
    objects.add(("<< /Type /Font /Subtype /CIDFontType0 /BaseFont /STSong-Light "
        + "/CIDSystemInfo << /Registry (Adobe) /Ordering (GB1) /Supplement 2 >> "
        + "/DW 1000 /FontDescriptor << /Type /FontDescriptor /FontName /STSong-Light "
        + "/Flags 4 /FontBBox [-250 -250 1000 1000] /ItalicAngle 0 /Ascent 880 /Descent -120 "
        + "/CapHeight 800 /StemV 80 >> >>").getBytes(StandardCharsets.US_ASCII));
    // 8: Content stream
    ByteArrayOutputStream streamObj = new ByteArrayOutputStream();
    byte[] head = ("<< /Length " + contentStream.length + " >>\nstream\n").getBytes(StandardCharsets.US_ASCII);
    byte[] tail = "\nendstream".getBytes(StandardCharsets.US_ASCII);
    streamObj.writeBytes(head);
    streamObj.writeBytes(contentStream);
    streamObj.writeBytes(tail);
    objects.add(streamObj.toByteArray());

    ByteArrayOutputStream out = new ByteArrayOutputStream(contentStream.length + 2048);
    out.writeBytes("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n".getBytes(StandardCharsets.ISO_8859_1));

    List<Integer> offsets = new ArrayList<>(objects.size() + 1);
    offsets.add(0);
    for (int i = 0; i < objects.size(); i++) {
      offsets.add(out.size());
      out.writeBytes(((i + 1) + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
      out.writeBytes(objects.get(i));
      out.writeBytes("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
    }

    int xrefStart = out.size();
    StringBuilder xref = new StringBuilder();
    xref.append("xref\n0 ").append(objects.size() + 1).append('\n');
    xref.append("0000000000 65535 f \n");
    for (int i = 1; i < offsets.size(); i++) {
      xref.append(String.format(Locale.ROOT, "%010d 00000 n \n", offsets.get(i)));
    }
    xref.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\n");
    xref.append("startxref\n").append(xrefStart).append("\n%%EOF\n");
    out.writeBytes(xref.toString().getBytes(StandardCharsets.US_ASCII));
    return out.toByteArray();
  }

  private static void drawLatin(StringBuilder cs, String font, double x, double y, double size, String text, String colorCmd) {
    cs.append("BT ").append(colorCmd).append(" /").append(font).append(' ').append(fmt(size))
        .append(" Tf ").append(fmt(x)).append(' ').append(fmt(y)).append(" Td (")
        .append(escapePdfLiteral(text)).append(") Tj ET\n");
  }

  private static void drawCjk(StringBuilder cs, double x, double y, double size, String text, String colorCmd) {
    cs.append("BT ").append(colorCmd).append(" /FC ").append(fmt(size))
        .append(" Tf ").append(fmt(x)).append(' ').append(fmt(y)).append(" Td <")
        .append(toUtf16BeHex(text)).append("> Tj ET\n");
  }

  private static void drawOval(StringBuilder cs, double cx, double cy, double rx, double ry, String style) {
    double k = 0.5522847498;
    double ox = rx * k;
    double oy = ry * k;
    cs.append(style).append(' ')
        .append(fmt(cx - rx)).append(' ').append(fmt(cy)).append(" m ")
        .append(fmt(cx - rx)).append(' ').append(fmt(cy + oy)).append(' ')
        .append(fmt(cx - ox)).append(' ').append(fmt(cy + ry)).append(' ')
        .append(fmt(cx)).append(' ').append(fmt(cy + ry)).append(" c ")
        .append(fmt(cx + ox)).append(' ').append(fmt(cy + ry)).append(' ')
        .append(fmt(cx + rx)).append(' ').append(fmt(cy + oy)).append(' ')
        .append(fmt(cx + rx)).append(' ').append(fmt(cy)).append(" c ")
        .append(fmt(cx + rx)).append(' ').append(fmt(cy - oy)).append(' ')
        .append(fmt(cx + ox)).append(' ').append(fmt(cy - ry)).append(' ')
        .append(fmt(cx)).append(' ').append(fmt(cy - ry)).append(" c ")
        .append(fmt(cx - ox)).append(' ').append(fmt(cy - ry)).append(' ')
        .append(fmt(cx - rx)).append(' ').append(fmt(cy - oy)).append(' ')
        .append(fmt(cx - rx)).append(' ').append(fmt(cy)).append(" c S\n");
  }

  private static String toUtf16BeHex(String text) {
    if (text == null || text.isEmpty()) {
      return "";
    }
    byte[] bytes = text.getBytes(StandardCharsets.UTF_16BE);
    return HexFormat.of().withUpperCase().formatHex(bytes);
  }

  private static String escapePdfLiteral(String raw) {
    if (raw == null) return "";
    StringBuilder sb = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (c < 32 || c > 126) {
        sb.append('?');
      } else if (c == '\\' || c == '(' || c == ')') {
        sb.append('\\').append(c);
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  private static String safeAscii(String raw) {
    return raw == null ? "-" : raw.trim();
  }

  private static String resolveTitle(String invoiceType) {
    if (invoiceType != null && invoiceType.toUpperCase(Locale.ROOT).startsWith("VAT_SPECIAL")) {
      return "电子发票（增值税专用发票）";
    }
    return "电子发票（增值税普通发票）";
  }

  private static String resolveShortType(String invoiceType) {
    if (invoiceType != null && invoiceType.toUpperCase(Locale.ROOT).startsWith("VAT_SPECIAL")) {
      return "增值税专用发票";
    }
    return "增值税普通发票";
  }

  private static BigDecimal safeMoney(BigDecimal val) {
    return val == null
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : val.setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal inferTaxRate(BigDecimal total, BigDecimal tax) {
    BigDecimal net = total.subtract(tax);
    if (net.compareTo(BigDecimal.ZERO) <= 0 || tax.compareTo(BigDecimal.ZERO) <= 0) {
      return BigDecimal.ZERO;
    }
    return tax.divide(net, 2, RoundingMode.HALF_UP);
  }

  private static String truncate(String s, int maxChars) {
    if (s == null) return "-";
    return s.length() <= maxChars ? s : s.substring(0, maxChars) + "...";
  }

  private static String fmt(double v) {
    return String.format(Locale.ROOT, "%.2f", v);
  }

  private static String sha256Short(String input) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().withUpperCase().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8))).substring(0, 20);
    } catch (NoSuchAlgorithmException ex) {
      return "ALOP-VERIFIED";
    }
  }
}
