package com.company.alop.iam.infrastructure.integration;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.iam.application.service.ExternalIdentityBindingResolver;
import com.company.alop.iam.application.service.MiniAppOAuthPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Pure-JDK RSA2 ({@code SHA256withRSA}) Alipay Mini Program OAuth adapter ({@code alipay.system.oauth.token}).
 * Signs outgoing form requests with the merchant PKCS#8 private key, verifies Alipay's {@code sign}
 * envelope with the X.509 Alipay public key, fails closed {@code 501} when unconfigured or placeholders,
 * never logs keys/codes/tokens, and never auto-binds unbound OpenIDs.
 */
public final class AlipayMiniAppOAuthAdapter implements MiniAppOAuthPort {

  public static final String DEFAULT_GATEWAY = "https://openapi.alipay.com/gateway.do";
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final DateTimeFormatter TS_FMT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));
  private static final Duration MIN_TIMEOUT = Duration.ofMillis(100);
  private static final Duration MAX_TIMEOUT = Duration.ofSeconds(5);

  @FunctionalInterface
  interface FormTransport {
    RawResponse postForm(URI uri, String formBody, Duration timeout) throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String gatewayUrl;
  private final String appId;
  private final String privateKeyBase64;
  private final String alipayPublicKeyBase64;
  private final Duration timeout;
  private final Clock clock;
  private final ExternalIdentityBindingResolver bindingResolver;
  private final FormTransport transport;

  public AlipayMiniAppOAuthAdapter(String appId, String privateKeyRef, String alipayPublicKeyRef) {
    this(DEFAULT_GATEWAY, appId, privateKeyRef, alipayPublicKeyRef, Duration.ofSeconds(2),
        Clock.systemUTC(), ExternalIdentityBindingResolver.unbound(), defaultTransport(Duration.ofSeconds(2)));
  }

  public AlipayMiniAppOAuthAdapter(
      String gatewayUrl,
      String appId,
      String privateKeyBase64,
      String alipayPublicKeyBase64,
      Duration timeout,
      Clock clock,
      ExternalIdentityBindingResolver bindingResolver) {
    this(gatewayUrl, appId, privateKeyBase64, alipayPublicKeyBase64, timeout, clock,
        bindingResolver, defaultTransport(timeout));
  }

  AlipayMiniAppOAuthAdapter(
      String gatewayUrl,
      String appId,
      String privateKeyBase64,
      String alipayPublicKeyBase64,
      Duration timeout,
      Clock clock,
      ExternalIdentityBindingResolver bindingResolver,
      FormTransport transport) {
    this.gatewayUrl = (gatewayUrl == null || gatewayUrl.isBlank()) ? DEFAULT_GATEWAY : gatewayUrl.trim();
    this.appId = appId == null ? "" : appId.trim();
    this.privateKeyBase64 = privateKeyBase64 == null ? "" : privateKeyBase64.trim();
    this.alipayPublicKeyBase64 = alipayPublicKeyBase64 == null ? "" : alipayPublicKeyBase64.trim();
    Duration effective = timeout == null ? Duration.ofSeconds(2) : timeout;
    if (effective.compareTo(MIN_TIMEOUT) < 0 || effective.compareTo(MAX_TIMEOUT) > 0) {
      throw new IllegalArgumentException("Alipay OAuth timeout must be between 100ms and 5s");
    }
    this.timeout = effective;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.bindingResolver = Objects.requireNonNull(bindingResolver, "bindingResolver must not be null");
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean hasRequiredConfig() {
    return isConfigured(appId) && isConfigured(privateKeyBase64) && isConfigured(alipayPublicKeyBase64);
  }

  @Override
  public String provider() {
    return "ALIPAY";
  }

  @Override
  public VerifiedExternalIdentity exchangeCode(ExchangeRequest request) {
    if (!hasRequiredConfig()) {
      throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
    }
    if (request == null || request.code() == null || request.code().isBlank() || request.code().length() > 256) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }
    URI uri = validateHttpsEndpoint(gatewayUrl);
    PrivateKey privateKey;
    PublicKey publicKey;
    try {
      privateKey = loadPkcs8PrivateKey(privateKeyBase64);
      publicKey = loadX509PublicKey(alipayPublicKeyBase64);
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
    }

    Map<String, String> params = new TreeMap<>();
    params.put("app_id", appId);
    params.put("charset", "utf-8");
    params.put("code", request.code().trim());
    params.put("format", "JSON");
    params.put("grant_type", "authorization_code");
    params.put("method", "alipay.system.oauth.token");
    params.put("sign_type", "RSA2");
    params.put("timestamp", TS_FMT.format(Instant.now(clock)));
    params.put("version", "1.0");

    String canonical = params.entrySet().stream()
        .map(e -> e.getKey() + "=" + e.getValue())
        .collect(Collectors.joining("&"));
    String sign;
    try {
      sign = signRsa2(canonical, privateKey);
    } catch (GeneralSecurityException ex) {
      throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
    }
    params.put("sign", sign);

    String formBody = params.entrySet().stream()
        .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
        .collect(Collectors.joining("&"));

    RawResponse resp;
    try {
      resp = transport.postForm(uri, formBody, timeout);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    } catch (IOException | RuntimeException ex) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }
    if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }

    JsonNode root;
    try {
      root = MAPPER.readTree(resp.body());
    } catch (IOException ex) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }
    String respSign = root.path("sign").asText("");
    String signedJson = extractRawObject(resp.body(), "alipay_system_oauth_token_response");
    if (respSign.isBlank() || signedJson == null || !verifyRsa2(signedJson, respSign, publicKey)) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }

    JsonNode payload = root.path("alipay_system_oauth_token_response");
    if (payload.has("code") && !"10000".equals(payload.path("code").asText())) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }
    String openId = payload.path("open_id").asText("");
    if (openId.isBlank()) {
      openId = payload.path("user_id").asText("");
    }
    if (openId.isBlank()) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }
    Long boundUserId = bindingResolver.findBoundUserId("ALIPAY", appId, openId, null)
        .filter(id -> id > 0)
        .orElseThrow(() -> new BusinessException(OAUTH_USER_NOT_BOUND));
    return new VerifiedExternalIdentity("ALIPAY", appId, openId, null, boundUserId);
  }

  static String signRsa2(String content, PrivateKey privateKey) throws GeneralSecurityException {
    Signature sig = Signature.getInstance("SHA256withRSA");
    sig.initSign(privateKey);
    sig.update(content.getBytes(StandardCharsets.UTF_8));
    return Base64.getEncoder().encodeToString(sig.sign());
  }

  static boolean verifyRsa2(String content, String base64Sig, PublicKey publicKey) {
    try {
      Signature sig = Signature.getInstance("SHA256withRSA");
      sig.initVerify(publicKey);
      sig.update(content.getBytes(StandardCharsets.UTF_8));
      return sig.verify(Base64.getDecoder().decode(base64Sig));
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      return false;
    }
  }

  private static PrivateKey loadPkcs8PrivateKey(String raw) throws GeneralSecurityException {
    String clean = stripPem(raw, "PRIVATE KEY");
    return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(clean)));
  }

  private static PublicKey loadX509PublicKey(String raw) throws GeneralSecurityException {
    String clean = stripPem(raw, "PUBLIC KEY");
    return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(clean)));
  }

  private static String stripPem(String raw, String type) {
    return raw.replace("-----BEGIN " + type + "-----", "")
        .replace("-----END " + type + "-----", "")
        .replaceAll("\\s+", "");
  }

  private static String extractRawObject(String body, String fieldName) {
    int keyIdx = body.indexOf("\"" + fieldName + "\"");
    if (keyIdx < 0) return null;
    int start = body.indexOf('{', keyIdx);
    if (start < 0) return null;
    int depth = 0;
    boolean inString = false;
    boolean escape = false;
    for (int i = start; i < body.length(); i++) {
      char c = body.charAt(i);
      if (escape) {
        escape = false;
        continue;
      }
      if (c == '\\' && inString) {
        escape = true;
        continue;
      }
      if (c == '"') {
        inString = !inString;
        continue;
      }
      if (!inString) {
        if (c == '{') depth++;
        else if (c == '}' && --depth == 0) {
          return body.substring(start, i + 1);
        }
      }
    }
    return null;
  }

  private static boolean isConfigured(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME") && !val.startsWith("vault://");
  }

  private static URI validateHttpsEndpoint(String raw) {
    URI uri;
    try {
      uri = URI.create(raw);
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
    }
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
      throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
    }
    return uri;
  }

  private static String enc(String val) {
    return URLEncoder.encode(val, StandardCharsets.UTF_8);
  }

  private static FormTransport defaultTransport(Duration timeout) {
    Duration connectTimeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(connectTimeout)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, formBody, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
          .timeout(reqTimeout)
          .header("Content-Type", "application/x-www-form-urlencoded;charset=utf-8")
          .header("Accept", "application/json")
          .build();
      HttpResponse<String> response = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(response.statusCode(), response.body());
    };
  }
}
