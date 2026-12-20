package com.company.alop.iam.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.io.IOException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class HttpCaptchaVerificationAdapterTest {

  @Test
  void failsClosedOnPlaceholderNonHttpsBlankTokenInvalidAndOutage() {
    HttpCaptchaVerificationAdapter placeholder = new HttpCaptchaVerificationAdapter(
        "https://captcha.example.com/siteverify", "CHANGE_ME", Duration.ofSeconds(2));
    assertFalse(placeholder.isConfigured());
    assertEquals("CAPTCHA_UNAVAILABLE",
        assertThrows(BusinessException.class, () -> placeholder.verifyOrThrow("tok")).error().code());

    HttpCaptchaVerificationAdapter httpOnly = new HttpCaptchaVerificationAdapter(
        "http://captcha.example.com/siteverify", "real-secret", Duration.ofSeconds(2));
    assertFalse(httpOnly.isConfigured());

    HttpCaptchaVerificationAdapter okAdapter = new HttpCaptchaVerificationAdapter(
        "https://captcha.example.com/siteverify", "real-secret", Duration.ofSeconds(2),
        (uri, json, timeout) -> new HttpCaptchaVerificationAdapter.RawResponse(200, "{\"success\":true}"));
    assertTrue(okAdapter.isConfigured());
    okAdapter.verifyOrThrow("valid-token-123");

    assertEquals("CAPTCHA_REQUIRED",
        assertThrows(BusinessException.class, () -> okAdapter.verifyOrThrow("   ")).error().code());

    HttpCaptchaVerificationAdapter rejectAdapter = new HttpCaptchaVerificationAdapter(
        "https://captcha.example.com/siteverify", "real-secret", Duration.ofSeconds(2),
        (uri, json, timeout) -> new HttpCaptchaVerificationAdapter.RawResponse(200, "{\"success\":false}"));
    assertEquals("CAPTCHA_INVALID",
        assertThrows(BusinessException.class, () -> rejectAdapter.verifyOrThrow("bad-token")).error().code());

    HttpCaptchaVerificationAdapter errorAdapter = new HttpCaptchaVerificationAdapter(
        "https://captcha.example.com/siteverify", "real-secret", Duration.ofSeconds(2),
        (uri, json, timeout) -> { throw new IOException("timeout"); });
    assertEquals("CAPTCHA_UNAVAILABLE",
        assertThrows(BusinessException.class, () -> errorAdapter.verifyOrThrow("tok")).error().code());

    HttpCaptchaVerificationAdapter status500Adapter = new HttpCaptchaVerificationAdapter(
        "https://captcha.example.com/siteverify", "real-secret", Duration.ofSeconds(2),
        (uri, json, timeout) -> new HttpCaptchaVerificationAdapter.RawResponse(500, "{}"));
    assertEquals("CAPTCHA_UNAVAILABLE",
        assertThrows(BusinessException.class, () -> status500Adapter.verifyOrThrow("tok")).error().code());
  }
}
