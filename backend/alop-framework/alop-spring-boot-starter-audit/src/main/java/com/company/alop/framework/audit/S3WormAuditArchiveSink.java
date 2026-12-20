package com.company.alop.framework.audit;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JDK AWS Signature Version 4 ({@code AWS4-HMAC-SHA256}) uploader storing cold audit batches
 * and SHA-256 manifests in an S3/MinIO Object Lock bucket using {@code COMPLIANCE} mode.
 * Fails closed when endpoint, bucket, or credentials are blank or {@code CHANGE_ME}.
 */
public final class S3WormAuditArchiveSink implements AuditArchiveSink {

  private static final DateTimeFormatter AMZ_DATE =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
  private static final DateTimeFormatter DATE_STAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

  @FunctionalInterface
  interface Transport {
    int put(URI uri, Map<String, String> headers, byte[] body, Duration timeout)
        throws IOException, InterruptedException;
  }

  private final String endpoint;
  private final String region;
  private final String bucket;
  private final String accessKey;
  private final String secretKey;
  private final long retentionDays;
  private final Duration timeout;
  private final Clock clock;
  private final Transport transport;

  public S3WormAuditArchiveSink(
      String endpoint,
      String region,
      String bucket,
      String accessKey,
      String secretKey,
      int retentionDays,
      Duration timeout,
      Clock clock) {
    this(endpoint, region, bucket, accessKey, secretKey, retentionDays, timeout, clock, defaultTransport(timeout));
  }

  S3WormAuditArchiveSink(
      String endpoint,
      String region,
      String bucket,
      String accessKey,
      String secretKey,
      int retentionDays,
      Duration timeout,
      Clock clock,
      Transport transport) {
    this.endpoint = endpoint == null ? "" : endpoint.trim();
    this.region = (region == null || region.isBlank()) ? "us-east-1" : region.trim();
    this.bucket = bucket == null ? "" : bucket.trim();
    this.accessKey = accessKey == null ? "" : accessKey.trim();
    this.secretKey = secretKey == null ? "" : secretKey.trim();
    this.retentionDays = Math.max(AuditRetentionPolicy.MIN_RETENTION_DAYS, retentionDays);
    this.timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(endpoint) && isReal(bucket) && isReal(accessKey) && isReal(secretKey) && validEndpoint(endpoint);
  }

  @Override
  public StoredArchive store(
      String keyPrefix,
      byte[] jsonlPayload,
      JdbcAuditLogArchiveExporter.ArchiveManifest manifest) throws IOException {
    if (!isConfigured()) {
      throw new IllegalStateException("S3 WORM audit archive sink is not configured");
    }
    Objects.requireNonNull(jsonlPayload, "jsonlPayload must not be null");
    Objects.requireNonNull(manifest, "manifest must not be null");
    if (manifest.recordCount() <= 0 || manifest.minId() == null || manifest.maxId() == null) {
      throw new IllegalArgumentException("Cannot archive an empty batch");
    }
    if (bucket.contains("/") || bucket.contains("..")) {
      throw new IllegalArgumentException("Invalid S3 bucket name");
    }
    String cleanPrefix = (keyPrefix == null ? "audit-archive" : keyPrefix.trim()).replaceAll("^/+|/+$", "");
    if (cleanPrefix.isEmpty() || cleanPrefix.contains("..")) {
      throw new IllegalArgumentException("Invalid archive keyPrefix");
    }
    String baseName = cleanPrefix + "/audit-" + manifest.minId() + "-" + manifest.maxId();
    String dataKey = baseName + ".jsonl";
    String manifestKey = baseName + ".manifest.json";

    Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    String retainUntil = manifest.exportedAt()
        .plus(Duration.ofDays(retentionDays))
        .truncatedTo(ChronoUnit.SECONDS)
        .toString();

    String actualSha256 = sha256Hex(jsonlPayload);
    if (!actualSha256.equalsIgnoreCase(manifest.sha256Hex())) {
      throw new IllegalArgumentException("Archive payload SHA-256 does not match manifest digest");
    }
    byte[] manifestBytes = buildManifestJson(manifest, dataKey, retainUntil).getBytes(StandardCharsets.UTF_8);

    putWormObject(dataKey, "application/x-ndjson", jsonlPayload, actualSha256, retainUntil, now);
    putWormObject(manifestKey, "application/json", manifestBytes, sha256Hex(manifestBytes), retainUntil, now);
    return new StoredArchive(dataKey, manifestKey, retainUntil);
  }

  private void putWormObject(
      String objectKey, String contentType, byte[] body, String payloadSha256, String retainUntil, Instant now)
      throws IOException {
    URI base = URI.create(endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint);
    String host = base.getPort() > 0 ? base.getHost() + ":" + base.getPort() : base.getHost();
    String basePath = base.getPath() == null ? "" : base.getPath().replaceAll("/+$", "");
    String canonicalUri = basePath + "/" + rfc3986(bucket) + "/"
        + Arrays.stream(objectKey.split("/"))
            .map(S3WormAuditArchiveSink::rfc3986)
            .collect(Collectors.joining("/"));

    String amzDate = AMZ_DATE.format(now);
    String dateStamp = DATE_STAMP.format(now);
    String scope = dateStamp + "/" + region + "/s3/aws4_request";

    TreeMap<String, String> headers = new TreeMap<>();
    headers.put("content-type", contentType);
    headers.put("host", host);
    headers.put("x-amz-content-sha256", payloadSha256);
    headers.put("x-amz-date", amzDate);
    headers.put("x-amz-object-lock-mode", "COMPLIANCE");
    headers.put("x-amz-object-lock-retain-until-date", retainUntil);

    String signedHeaders = String.join(";", headers.keySet());
    String canonicalHeaders = headers.entrySet().stream()
        .map(e -> e.getKey() + ":" + e.getValue() + "\n")
        .collect(Collectors.joining());
    String canonicalRequest = "PUT\n"
        + canonicalUri + "\n"
        + "\n"
        + canonicalHeaders + "\n"
        + signedHeaders + "\n"
        + payloadSha256;

    String authorization;
    try {
      String stringToSign = "AWS4-HMAC-SHA256\n"
          + amzDate + "\n"
          + scope + "\n"
          + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));
      byte[] signingKey = deriveSigningKey(secretKey, dateStamp, region, "s3");
      String signature = HexFormat.of().formatHex(hmacSha256(signingKey, stringToSign));
      authorization = "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope
          + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("AWS SigV4 signing failed for audit archive", ex);
    }

    Map<String, String> wireHeaders = new TreeMap<>(headers);
    wireHeaders.put("authorization", authorization);
    URI target = URI.create(base.getScheme() + "://" + host + canonicalUri);
    try {
      int status = transport.put(target, wireHeaders, body, timeout);
      if (status < 200 || status >= 300) {
        throw new IllegalStateException("S3 WORM archive upload rejected with HTTP " + status);
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("S3 WORM archive upload interrupted", ex);
    }
  }

  private static String buildManifestJson(
      JdbcAuditLogArchiveExporter.ArchiveManifest m, String dataKey, String retainUntil) {
    return "{\"dataObjectKey\":\"" + esc(dataKey)
        + "\",\"recordCount\":" + m.recordCount()
        + ",\"minId\":" + m.minId()
        + ",\"maxId\":" + m.maxId()
        + ",\"archiveCutoff\":\"" + m.archiveCutoff()
        + "\",\"exportedAt\":\"" + m.exportedAt()
        + "\",\"sha256Hex\":\"" + m.sha256Hex()
        + "\",\"objectLockMode\":\"COMPLIANCE\""
        + ",\"retainUntil\":\"" + retainUntil + "\"}";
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

  private static String sha256Hex(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }

  private static String rfc3986(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8)
        .replace("+", "%20")
        .replace("*", "%2A")
        .replace("%7E", "~");
  }

  private static String esc(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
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

  private static Transport defaultTransport(Duration timeout) {
    Duration eff = timeout == null ? Duration.ofSeconds(10) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(eff)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, headers, body, reqTimeout) -> {
      HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
          .PUT(HttpRequest.BodyPublishers.ofByteArray(body))
          .timeout(reqTimeout);
      // HttpClient manages the Host header automatically and rejects explicit overrides.
      headers.forEach((k, v) -> {
        if (!"host".equalsIgnoreCase(k)) {
          builder.header(k, v);
        }
      });
      HttpResponse<Void> resp = client.send(builder.build(), HttpResponse.BodyHandlers.discarding());
      return resp.statusCode();
    };
  }
}
