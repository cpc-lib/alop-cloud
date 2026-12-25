package com.company.alop.finance.infrastructure.reconciliation;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Archives raw official statement CSV files into RustFS (S3-compatible object storage)
 * under tenant-isolated deterministic object keys with SHA-256 verification header.
 */
public class RustfsRawStatementArchiveAdapter implements RawStatementArchivePort {

  private static final ErrorDefinition ARCHIVE_NOT_CONFIGURED =
      new ErrorDefinition("RUSTFS_ARCHIVE_NOT_CONFIGURED", 503, false,
          "RustFS endpoint or bucket is not configured for statement archiving");
  private static final ErrorDefinition ARCHIVE_FAILED =
      new ErrorDefinition("RUSTFS_ARCHIVE_FAILED", 503, true,
          "Failed to archive raw statement file to RustFS");

  private final String endpoint;
  private final String bucket;
  private final HttpClient httpClient;

  public RustfsRawStatementArchiveAdapter(String endpoint, String bucket) {
    this(endpoint, bucket, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
  }

  public RustfsRawStatementArchiveAdapter(String endpoint, String bucket, HttpClient httpClient) {
    this.endpoint = endpoint == null ? "" : endpoint.trim().replaceAll("/+$", "");
    this.bucket = bucket == null ? "" : bucket.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  public static String buildObjectKey(
      long tenantId, String channel, LocalDate statementDate, String sha256Hex) {
    String prefix = (sha256Hex != null && sha256Hex.length() >= 12) ? sha256Hex.substring(0, 12) : "raw";
    return "reconciliation/" + tenantId + "/" + channel.toUpperCase() + "/" + statementDate + "/" + prefix + ".csv";
  }

  @Override
  public ArchivedStatementFile archive(
      long tenantId,
      String channel,
      LocalDate statementDate,
      String rawContent,
      String sha256Hex) {
    if (endpoint.isEmpty() || bucket.isEmpty()) {
      throw new BusinessException(ARCHIVE_NOT_CONFIGURED);
    }
    byte[] bytes = rawContent.getBytes(StandardCharsets.UTF_8);
    String objectKey = buildObjectKey(tenantId, channel, statementDate, sha256Hex);
    URI uri = URI.create(endpoint + "/" + bucket + "/" + objectKey);
    HttpRequest request = HttpRequest.newBuilder(uri)
        .timeout(Duration.ofSeconds(15))
        .header("Content-Type", "text/csv; charset=utf-8")
        .header("X-Amz-Content-Sha256", sha256Hex)
        .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
        .build();
    try {
      HttpResponse<Void> resp = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new BusinessException(ARCHIVE_FAILED);
      }
      return new ArchivedStatementFile(bucket, objectKey, sha256Hex, bytes.length, "RUSTFS");
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      throw new BusinessException(ARCHIVE_FAILED);
    }
  }
}
