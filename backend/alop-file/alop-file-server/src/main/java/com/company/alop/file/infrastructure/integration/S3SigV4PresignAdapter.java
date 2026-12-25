package com.company.alop.file.infrastructure.integration;

import com.company.alop.file.application.service.ObjectStoragePresignPort;
import com.company.alop.framework.common.error.BusinessException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JDK AWS Signature Version 4 ({@code AWS4-HMAC-SHA256}) presigned URL generator
 * compatible with RustFS, AWS S3, and S3-compatible object stores (path-style addressing).
 * Fails closed with {@code 501} when endpoint/accessKey/secretKey are blank or {@code CHANGE_ME}.
 */
public final class S3SigV4PresignAdapter implements ObjectStoragePresignPort {

  private static final DateTimeFormatter AMZ_DATE =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
  private static final DateTimeFormatter DATE_STAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
  private static final String UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD";

  private final String endpoint;
  private final String region;
  private final String accessKey;
  private final String secretKey;
  private final Clock clock;

  public S3SigV4PresignAdapter(String endpoint, String region, String accessKey, String secretKey, Clock clock) {
    this.endpoint = endpoint == null ? "" : endpoint.trim();
    this.region = (region == null || region.isBlank()) ? "us-east-1" : region.trim();
    this.accessKey = accessKey == null ? "" : accessKey.trim();
    this.secretKey = secretKey == null ? "" : secretKey.trim();
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public boolean isConfigured() {
    return isReal(endpoint) && isReal(accessKey) && isReal(secretKey) && validEndpoint(endpoint);
  }

  @Override
  public PresignedUrl presignPut(String bucket, String objectKey, String contentType, int expiresSeconds) {
    return presign("PUT", bucket, objectKey, expiresSeconds);
  }

  @Override
  public PresignedUrl presignGet(String bucket, String objectKey, int expiresSeconds) {
    return presign("GET", bucket, objectKey, expiresSeconds);
  }

  private PresignedUrl presign(String method, String bucket, String objectKey, int expiresSeconds) {
    if (!isConfigured()) {
      throw new BusinessException(STORAGE_PROVIDER_NOT_CONFIGURED);
    }
    if (bucket == null || bucket.isBlank() || bucket.contains("/") || bucket.contains("..")) {
      throw new IllegalArgumentException("Invalid bucket name");
    }
    if (objectKey == null || objectKey.isBlank() || objectKey.startsWith("/") || objectKey.contains("..")) {
      throw new IllegalArgumentException("Invalid objectKey");
    }
    int ttl = Math.max(60, Math.min(expiresSeconds, 3600));
    URI base = URI.create(endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint);
    String host = base.getPort() > 0 ? base.getHost() + ":" + base.getPort() : base.getHost();
    String basePath = base.getPath() == null ? "" : base.getPath().replaceAll("/+$", "");
    String canonicalUri = basePath + "/" + encodePathSegment(bucket.trim()) + "/"
        + java.util.Arrays.stream(objectKey.trim().split("/"))
            .map(S3SigV4PresignAdapter::encodePathSegment)
            .collect(Collectors.joining("/"));

    Instant now = clock.instant();
    String amzDate = AMZ_DATE.format(now);
    String dateStamp = DATE_STAMP.format(now);
    String scope = dateStamp + "/" + region + "/s3/aws4_request";

    Map<String, String> query = new TreeMap<>();
    query.put("X-Amz-Algorithm", "AWS4-HMAC-SHA256");
    query.put("X-Amz-Credential", accessKey + "/" + scope);
    query.put("X-Amz-Date", amzDate);
    query.put("X-Amz-Expires", Integer.toString(ttl));
    query.put("X-Amz-SignedHeaders", "host");

    String canonicalQuery = query.entrySet().stream()
        .map(e -> rfc3986(e.getKey()) + "=" + rfc3986(e.getValue()))
        .collect(Collectors.joining("&"));
    String canonicalHeaders = "host:" + host + "\n";
    String canonicalRequest = method + "\n"
        + canonicalUri + "\n"
        + canonicalQuery + "\n"
        + canonicalHeaders + "\n"
        + "host\n"
        + UNSIGNED_PAYLOAD;

    try {
      String stringToSign = "AWS4-HMAC-SHA256\n"
          + amzDate + "\n"
          + scope + "\n"
          + sha256Hex(canonicalRequest);
      byte[] signingKey = deriveSigningKey(secretKey, dateStamp, region, "s3");
      String signature = HexFormat.of().formatHex(hmacSha256(signingKey, stringToSign));
      String fullUrl = base.getScheme() + "://" + host + canonicalUri + "?" + canonicalQuery
          + "&X-Amz-Signature=" + signature;
      return new PresignedUrl(method, fullUrl, now.plusSeconds(ttl));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("AWS SigV4 signing failed", ex);
    }
  }

  private static byte[] deriveSigningKey(String secret, String dateStamp, String region, String service)
      throws GeneralSecurityException {
    byte[] kDate = hmacSha256(("AWS4" + secret).getBytes(StandardCharsets.UTF_8), dateStamp);
    byte[] kRegion = hmacSha256(kDate, region);
    byte[] kService = hmacSha256(kRegion, service);
    return hmacSha256(kService, "aws4_request");
  }

  private static byte[] hmacSha256(byte[] key, String data) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key, "HmacSHA256"));
    return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
  }

  private static String sha256Hex(String data) throws GeneralSecurityException {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    return HexFormat.of().formatHex(md.digest(data.getBytes(StandardCharsets.UTF_8)));
  }

  private static String encodePathSegment(String seg) {
    return rfc3986(seg);
  }

  private static String rfc3986(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8)
        .replace("+", "%20")
        .replace("*", "%2A")
        .replace("%7E", "~");
  }

  private static boolean isReal(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME");
  }

  private static boolean validEndpoint(String raw) {
    try {
      URI u = URI.create(raw);
      String sch = u.getScheme();
      return ("https".equalsIgnoreCase(sch) || "http".equalsIgnoreCase(sch))
          && u.getHost() != null && !u.getHost().isBlank();
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }
}
