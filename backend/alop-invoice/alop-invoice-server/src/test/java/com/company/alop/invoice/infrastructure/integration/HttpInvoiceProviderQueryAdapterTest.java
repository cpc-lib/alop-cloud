package com.company.alop.invoice.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class HttpInvoiceProviderQueryAdapterTest {

  @Test
  void failsClosedWhenUnconfiguredAndMapsVerifiedIssuedResponse() {
    var uncfg = new HttpInvoiceProviderQueryAdapter("https://tax.example.com", "CHANGE_ME", Duration.ofSeconds(2),
        (uri, key, t) -> new HttpInvoiceProviderQueryAdapter.RawResponse(200, "{\"status\":\"ISSUED\",\"invoiceNo\":\"1\"}"));
    assertFalse(uncfg.isConfigured());
    assertEquals("UNKNOWN", uncfg.queryInvoiceIssue(10L, "REQ-1").status());

    var ok = new HttpInvoiceProviderQueryAdapter("https://tax.example.com", "api-key", Duration.ofSeconds(2),
        (uri, key, t) -> new HttpInvoiceProviderQueryAdapter.RawResponse(200,
            "{\"status\":\"ISSUED\",\"invoiceNo\":\"INV-9\",\"provider\":\"NUONUO\",\"amount\":\"100.00\",\"taxAmount\":\"6.00\"}"));
    var out = ok.queryInvoiceIssue(10L, "REQ-1");
    assertEquals("ISSUED", out.status());
    assertEquals("INV-9", out.invoiceNo());
    assertEquals(new BigDecimal("100.00"), out.amount());

    var missingNo = new HttpInvoiceProviderQueryAdapter("https://tax.example.com", "api-key", Duration.ofSeconds(2),
        (uri, key, t) -> new HttpInvoiceProviderQueryAdapter.RawResponse(200, "{\"status\":\"ISSUED\"}"));
    assertEquals("UNKNOWN", missingNo.queryInvoiceIssue(10L, "REQ-1").status());
  }
}
