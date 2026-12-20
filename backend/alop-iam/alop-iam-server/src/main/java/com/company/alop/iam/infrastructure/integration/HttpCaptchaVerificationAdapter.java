package com.company.alop.iam.infrastructure.integration;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.iam.application.service.CaptchaVerificationPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-JDK HTTPS captcha verification adapter compatible with JSON {@code siteverify} endpoints
 * returning {@code {"success": true|false}}. Fails closed on blank tokens, non-200 responses,
 * transport errors, or placeholder ({@code CHANGE_ME}) configuration. Never logs tokens or secrets.
 */
public final class HttpCaptchaVerificationAdapter implements CaptchaVerificationPort {

  private static final int MAX_TOKEN_LENGTH = 2048;
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @FunctionalInterface
  interface Transport {
    RawResponse postJson(URI uri, String json, Duration timeout) throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String endpoint;
  private final String secret;
  private final Duration timeout;
  private final Transport transport;

  public HttpCaptchaVerificationAdapter(String endpoint, String secret, Duration timeout) {
    this(endpoint, secret, timeout, defaultTransport(timeout));
  }

  HttpCaptchaVerificationAdapter(String endpoint, String secret, Duration timeout, Transport transport) {
    this.endpoint = endpoint == null ? "" : endpoint.trim();
    this.secret = secret == null ? "" : secret.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(endpoint) && isReal(secret) && isHttps(endpoint);
  }

  @Override
  public void verifyOrThrow(String captchaToken) {
    if (!isConfigured()) {
      throw new BusinessException(CAPTCHA_UNAVAILABLE);
    }
    if (captchaToken == null || captchaToken.isBlank()) {
      throw new BusinessException(CAPTCHA_REQUIRED);
    }
    String token = captchaToken.trim();
    if (token.length() > MAX_TOKEN_LENGTH) {
      throw new BusinessException(CAPTCHA_INVALID);
    }
    try {
      String payload = MAPPER.writeValueAsString(Map.of("secret", secret, "response", token));
      RawResponse resp = transport.postJson(URI.create(endpoint), payload, timeout);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
        throw new BusinessException(CAPTCHA_UNAVAILABLE);
      }
      JsonNode node = MAPPER.readTree(resp.body());
      if (node == null || !node.path("success").asBoolean(false)) {
        throw new BusinessException(CAPTCHA_INVALID);
      }
    } catch (BusinessException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(CAPTCHA_UNAVAILABLE);
    } catch (IOException ex) {
      throw new BusinessException(CAPTCHA_UNAVAILABLE);
    }
  }

  private static boolean isReal(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME");
  }

  private static boolean isHttps(String raw) {
    try {
      URI u = URI.create(raw);
      return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && !u.getHost().isBlank();
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  private static Transport defaultTransport(Duration timeout) {
    Duration eff = timeout == null ? Duration.ofSeconds(2) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(eff)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, json, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
          .timeout(reqTimeout)
          .header("Content-Type", "application/json")
          .build();
      HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(r.statusCode(), r.body());
    };
  }
}
