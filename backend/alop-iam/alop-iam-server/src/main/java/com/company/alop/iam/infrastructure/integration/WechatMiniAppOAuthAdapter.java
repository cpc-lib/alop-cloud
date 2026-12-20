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
import java.time.Duration;
import java.util.Objects;

/**
 * Pluggable WeChat Mini Program {@code jscode2session} adapter.
 * Fails closed with {@code 501 OAUTH_PROVIDER_NOT_CONFIGURED} when credentials are missing or placeholders,
 * never logs authorization codes or app secrets, and never auto-binds unbound OpenIDs.
 */
public final class WechatMiniAppOAuthAdapter implements MiniAppOAuthPort {

  public static final String DEFAULT_ENDPOINT = "https://api.weixin.qq.com/sns/jscode2session";
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Duration MIN_TIMEOUT = Duration.ofMillis(100);
  private static final Duration MAX_TIMEOUT = Duration.ofSeconds(5);

  @FunctionalInterface
  interface Transport {
    RawResponse get(URI uri, Duration timeout) throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String endpoint;
  private final String appId;
  private final String appSecret;
  private final Duration timeout;
  private final ExternalIdentityBindingResolver bindingResolver;
  private final Transport transport;

  public WechatMiniAppOAuthAdapter(
      String endpoint,
      String appId,
      String appSecret,
      Duration timeout,
      ExternalIdentityBindingResolver bindingResolver) {
    this(endpoint, appId, appSecret, timeout, bindingResolver, defaultTransport(timeout));
  }

  WechatMiniAppOAuthAdapter(
      String endpoint,
      String appId,
      String appSecret,
      Duration timeout,
      ExternalIdentityBindingResolver bindingResolver,
      Transport transport) {
    this.endpoint = (endpoint == null || endpoint.isBlank()) ? DEFAULT_ENDPOINT : endpoint.trim();
    this.appId = appId == null ? "" : appId.trim();
    this.appSecret = appSecret == null ? "" : appSecret.trim();
    Duration effective = timeout == null ? Duration.ofSeconds(2) : timeout;
    if (effective.compareTo(MIN_TIMEOUT) < 0 || effective.compareTo(MAX_TIMEOUT) > 0) {
      throw new IllegalArgumentException("WeChat OAuth timeout must be between 100ms and 5s");
    }
    this.timeout = effective;
    this.bindingResolver = Objects.requireNonNull(bindingResolver, "bindingResolver must not be null");
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  @Override
  public String provider() {
    return "WECHAT";
  }

  @Override
  public VerifiedExternalIdentity exchangeCode(ExchangeRequest request) {
    if (!isConfigured(appId) || !isConfigured(appSecret)) {
      throw new BusinessException(OAUTH_PROVIDER_NOT_CONFIGURED);
    }
    if (request == null || request.code() == null || request.code().isBlank() || request.code().length() > 256) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }
    URI base = validateHttpsEndpoint(endpoint);
    String sep = base.getQuery() == null ? "?" : "&";
    String url = base + sep
        + "appid=" + enc(appId)
        + "&secret=" + enc(appSecret)
        + "&js_code=" + enc(request.code().trim())
        + "&grant_type=authorization_code";

    RawResponse resp;
    try {
      resp = transport.get(URI.create(url), timeout);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    } catch (IOException | RuntimeException ex) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }
    if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }

    JsonNode node;
    try {
      node = MAPPER.readTree(resp.body());
    } catch (IOException ex) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }
    if (node == null) {
      throw new BusinessException(OAUTH_PROVIDER_UNAVAILABLE);
    }
    int errCode = node.path("errcode").asInt(0);
    if (errCode != 0) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }
    String openId = node.path("openid").asText("");
    if (openId.isBlank()) {
      throw new BusinessException(OAUTH_CODE_INVALID);
    }
    String unionId = node.hasNonNull("unionid") ? node.path("unionid").asText(null) : null;
    Long boundUserId = bindingResolver.findBoundUserId("WECHAT", appId, openId, unionId)
        .filter(id -> id > 0)
        .orElseThrow(() -> new BusinessException(OAUTH_USER_NOT_BOUND));
    return new VerifiedExternalIdentity("WECHAT", appId, openId, unionId, boundUserId);
  }

  private static boolean isConfigured(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME");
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

  private static Transport defaultTransport(Duration timeout) {
    Duration connectTimeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(connectTimeout)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .GET()
          .timeout(reqTimeout)
          .header("Accept", "application/json")
          .build();
      HttpResponse<String> response = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(response.statusCode(), response.body());
    };
  }
}
