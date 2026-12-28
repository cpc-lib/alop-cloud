package cc.ivera.alop.agreement.infrastructure.client;

import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * HTTP adapter to Reservation/Asset internal endpoints for sign Saga commit/query/release.
 * 5xx/IO outcomes map to UNKNOWN so callers never blindly retry an ambiguous asset commit.
 */
public class HttpReservationAssetClient implements ReservationCommitPort {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final String baseUrl;
  private final HttpClient httpClient;
  private final String internalToken;

  public HttpReservationAssetClient(String baseUrl) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), null);
  }

  public HttpReservationAssetClient(String baseUrl, String internalToken) {
    this(baseUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), internalToken);
  }

  public HttpReservationAssetClient(String baseUrl, HttpClient httpClient) {
    this(baseUrl, httpClient, null);
  }

  public HttpReservationAssetClient(String baseUrl, HttpClient httpClient, String internalToken) {
    this.baseUrl = normalizeBaseUrl(baseUrl);
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    this.internalToken = internalToken == null ? "" : internalToken.trim();
  }

  @Override
  public Result commitReservation(long tenantId, long reservationId, long agreementId, String requestId) {
    try {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("agreementId", agreementId);
      body.put("requestId", requestId);
      body.put("version", 0);
      HttpResponse<String> response = send("POST",
          "/internal/v1/reservations/" + reservationId + "/commit", tenantId, requestId,
          MAPPER.writeValueAsString(body));
      int status = response.statusCode();
      if (status == 401 || status == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (status >= 200 && status < 300) {
        JsonNode root = parse(response.body());
        if (root != null && root.has("code") && !"0".equals(root.path("code").asText())) {
          return Result.FAILED;
        }
        return Result.COMMITTED;
      }
      if (status >= 500 || status == 408 || status == 429) {
        return Result.UNKNOWN;
      }
      return Result.FAILED;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      return Result.UNKNOWN;
    }
  }

  @Override
  public Result queryCommitStatus(long tenantId, long reservationId, String requestId) {
    try {
      HttpResponse<String> response = send("GET",
          "/internal/v1/reservations/" + reservationId, tenantId, requestId, null);
      int status = response.statusCode();
      if (status == 401 || status == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (status >= 200 && status < 300) {
        JsonNode root = parse(response.body());
        JsonNode data = root == null ? null : root.path("data");
        String reservationStatus = data == null ? "" : data.path("status").asText("");
        if ("COMMITTED".equalsIgnoreCase(reservationStatus)
            || "CONFIRMED".equalsIgnoreCase(reservationStatus)) {
          return Result.COMMITTED;
        }
        if ("FAILED".equalsIgnoreCase(reservationStatus)
            || "CANCELLED".equalsIgnoreCase(reservationStatus)
            || "EXPIRED".equalsIgnoreCase(reservationStatus)
            || "RELEASED".equalsIgnoreCase(reservationStatus)) {
          return Result.FAILED;
        }
        return Result.UNKNOWN;
      }
      if (status == 404) return Result.FAILED;
      return Result.UNKNOWN;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      return Result.UNKNOWN;
    }
  }

  @Override
  public void releaseCommittedReservation(long tenantId, long reservationId, String requestId) {
    try {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("reason", "AGREEMENT_LOCAL_COMMIT_FAILED");
      body.put("requestId", requestId);
      HttpResponse<String> response = send("POST",
          "/internal/v1/reservations/" + reservationId + "/release", tenantId, requestId,
          MAPPER.writeValueAsString(body));
      int status = response.statusCode();
      if (status == 401 || status == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (status < 200 || status >= 300) {
        throw new IllegalStateException("ReleaseCommittedReservation failed with HTTP " + status);
      }
    } catch (IOException ex) {
      throw new IllegalStateException("ReleaseCommittedReservation I/O failure", ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("ReleaseCommittedReservation interrupted", ex);
    }
  }

  private HttpResponse<String> send(
      String method, String path, long tenantId, String requestId, String jsonBody)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
        .timeout(Duration.ofSeconds(5))
        .header("X-Tenant-Id", Long.toString(tenantId))
        .header("X-Request-Id", requestId == null ? "" : requestId)
        .header("Accept", "application/json");
    if (!internalToken.isEmpty()) {
      builder.header(INTERNAL_TOKEN_HEADER, internalToken);
    }
    if ("GET".equals(method)) {
      builder.GET();
    } else {
      builder.header("Content-Type", "application/json");
      builder.method(method, HttpRequest.BodyPublishers.ofString(jsonBody == null ? "{}" : jsonBody));
    }
    return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static JsonNode parse(String body) {
    if (body == null || body.isBlank()) return null;
    try {
      return MAPPER.readTree(body);
    } catch (Exception ex) {
      return null;
    }
  }

  private static String normalizeBaseUrl(String baseUrl) {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("baseUrl must not be blank");
    }
    String value = baseUrl.trim();
    while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
    return value;
  }
}
