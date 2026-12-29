package cc.ivera.alop.framework.common.workflow;

import cc.ivera.alop.framework.common.error.BusinessException;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency JDK {@link HttpClient} adapter calling {@code alop-workflow}
 * {@code /internal/workflow/v1/**} endpoints with fail-closed semantics.
 * Sends only compact routing variables (never full business aggregates or PII).
 */
public class HttpWorkflowApprovalAdapter implements WorkflowApprovalPort {

  public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private static final Pattern INSTANCE_RECORD_ID_PAT = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
  private static final Pattern INSTANCE_ID_PAT = Pattern.compile("\"instanceId\"\\s*:\\s*\"([^\"]+)\"");
  private static final Pattern PROCESS_KEY_PAT = Pattern.compile("\"processKey\"\\s*:\\s*\"([^\"]+)\"");
  private static final Pattern STATUS_PAT = Pattern.compile("\"status\"\\s*:\\s*\"([^\"]+)\"");
  private static final Pattern INITIAL_TASK_PAT =
      Pattern.compile("\"initialTask\"\\s*:\\s*\\{[^}]*\"id\"\\s*:\\s*(\\d+)");

  private final String baseUrl;
  private final String internalToken;
  private final HttpClient httpClient;

  public HttpWorkflowApprovalAdapter(String baseUrl, String internalToken) {
    this(baseUrl, internalToken, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
  }

  public HttpWorkflowApprovalAdapter(String baseUrl, String internalToken, HttpClient httpClient) {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("workflow baseUrl must not be blank");
    }
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl.trim();
    this.internalToken = internalToken == null ? "" : internalToken.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public ApprovalSnapshot startApproval(StartApprovalRequest req) {
    Objects.requireNonNull(req, "request must not be null");
    if (internalToken.isEmpty()) {
      throw new BusinessException(WORKFLOW_NOT_CONFIGURED);
    }
    String json = "{"
        + "\"tenantId\":" + req.tenantId()
        + ",\"starterId\":" + req.starterId()
        + ",\"processKey\":\"" + esc(req.processKey()) + "\""
        + ",\"processVersion\":" + (req.processVersion() > 0 ? req.processVersion() : 1)
        + ",\"businessType\":\"" + esc(req.businessType()) + "\""
        + ",\"businessId\":" + req.businessId()
        + optionalJsonField("amountLevel", req.amountLevel())
        + optionalJsonField("discountLevel", req.discountLevel())
        + optionalJsonField("creditLevel", req.creditLevel())
        + "}";
    HttpRequest httpReq = HttpRequest.newBuilder()
        .uri(URI.create(baseUrl + "/internal/workflow/v1/instances"))
        .timeout(Duration.ofSeconds(5))
        .header("Content-Type", "application/json")
        .header("X-Tenant-Id", Long.toString(req.tenantId()))
        .header(INTERNAL_TOKEN_HEADER, internalToken)
        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
        .build();
    try {
      HttpResponse<String> resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new BusinessException(WORKFLOW_UNAVAILABLE);
      }
      return parseSnapshot(resp.body()).orElseThrow(() -> new BusinessException(WORKFLOW_UNAVAILABLE));
    } catch (BusinessException ex) {
      throw ex;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
    }
  }

  @Override
  public Optional<ApprovalSnapshot> findApproval(long tenantId, String businessType, long businessId) {
    if (internalToken.isEmpty()) {
      throw new BusinessException(WORKFLOW_NOT_CONFIGURED);
    }
    String qs = "tenantId=" + tenantId
        + "&businessType=" + URLEncoder.encode(businessType, StandardCharsets.UTF_8)
        + "&businessId=" + businessId;
    HttpRequest httpReq = HttpRequest.newBuilder()
        .uri(URI.create(baseUrl + "/internal/workflow/v1/instances?" + qs))
        .timeout(Duration.ofSeconds(5))
        .header("X-Tenant-Id", Long.toString(tenantId))
        .header(INTERNAL_TOKEN_HEADER, internalToken)
        .GET()
        .build();
    try {
      HttpResponse<String> resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() == 404 || resp.statusCode() == 403) {
        // 404 / TENANT_ACCESS_DENIED when no workflow instance exists yet for this business key
        if (resp.body() != null && resp.body().contains("INTERNAL_ACCESS_DENIED")) {
          throw new BusinessException(WORKFLOW_UNAVAILABLE);
        }
        return Optional.empty();
      }
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new BusinessException(WORKFLOW_UNAVAILABLE);
      }
      return parseSnapshot(resp.body());
    } catch (BusinessException ex) {
      throw ex;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new BusinessException(WORKFLOW_UNAVAILABLE);
    }
  }

  static Optional<ApprovalSnapshot> parseSnapshot(String body) {
    if (body == null || body.isBlank()) {
      return Optional.empty();
    }
    String instanceId = match(INSTANCE_ID_PAT, body);
    String status = match(STATUS_PAT, body);
    if (instanceId == null || status == null) {
      return Optional.empty();
    }
    String recIdStr = match(INSTANCE_RECORD_ID_PAT, body);
    long recId = recIdStr == null ? 0L : Long.parseLong(recIdStr);
    String processKey = match(PROCESS_KEY_PAT, body);
    String taskStr = match(INITIAL_TASK_PAT, body);
    Long taskId = taskStr == null ? null : Long.parseLong(taskStr);
    return Optional.of(new ApprovalSnapshot(recId, instanceId, processKey == null ? "" : processKey, status, taskId));
  }

  private static String match(Pattern p, String text) {
    Matcher m = p.matcher(text);
    return m.find() ? m.group(1) : null;
  }

  private static String optionalJsonField(String key, String value) {
    if (value == null || value.isBlank()) {
      return "";
    }
    return ",\"" + key + "\":\"" + esc(value.trim()) + "\"";
  }

  private static String esc(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
