package com.company.alop.payment.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class HttpPaymentProviderQueryAdapterTest {

  @Test
  void signsQueriesAndFailsClosedToUnknownWhenUnconfiguredOrAmbiguous() {
    var uncfg = new HttpPaymentProviderQueryAdapter("https://pay.example.com", "CHANGE_ME", Duration.ofSeconds(2),
        (uri, sig, t) -> new HttpPaymentProviderQueryAdapter.RawResponse(200, "{\"outcome\":\"SUCCEEDED\"}"));
    assertFalse(uncfg.isConfigured());
    assertEquals("UNKNOWN", uncfg.queryPayment(10L, "WECHAT", "PAY-1").outcome());

    var adapter = new HttpPaymentProviderQueryAdapter("https://pay.example.com", "test-secret", Duration.ofSeconds(2),
        (uri, sig, t) -> {
          assertTrue(sig != null && sig.length() == 64);
          return new HttpPaymentProviderQueryAdapter.RawResponse(200,
              "{\"outcome\":\"SUCCEEDED\",\"providerTradeNo\":\"WX-1\",\"amount\":\"100.00\",\"currency\":\"CNY\"}");
        });
    assertTrue(adapter.isConfigured());
    var res = adapter.queryPayment(10L, "WECHAT", "PAY-1");
    assertEquals("SUCCEEDED", res.outcome());
    assertEquals("WX-1", res.providerTradeNo());
    assertEquals(new BigDecimal("100.00"), res.amount());
    assertEquals("CNY", res.currency());

    var incomplete = new HttpPaymentProviderQueryAdapter("https://pay.example.com", "test-secret", Duration.ofSeconds(2),
        (uri, sig, t) -> new HttpPaymentProviderQueryAdapter.RawResponse(200, "{\"outcome\":\"SUCCEEDED\"}"));
    assertEquals("UNKNOWN", incomplete.queryPayment(10L, "WECHAT", "PAY-1").outcome());
  }
}
