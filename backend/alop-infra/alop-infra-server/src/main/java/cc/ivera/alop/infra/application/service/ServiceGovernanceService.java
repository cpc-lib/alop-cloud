package cc.ivera.alop.infra.application.service;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.infra.api.enums.AuditCategory;
import cc.ivera.alop.infra.domain.audit.AuditEntry;
import cc.ivera.alop.infra.domain.repository.AuditLogRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Microservice governance observation & guarded Sentinel rule tuning service backed by Nacos Open API.
 *
 * <p>Aggregates:
 * <ul>
 *   <li>Nacos service discovery topology ({@code ALOP_GROUP}, including mTLS {@code secure=true})</li>
 *   <li>Apache Dubbo 3 Triple provider registrations ({@code DEFAULT_GROUP})</li>
 *   <li>Non-secret Sentinel JSON dynamic rules ({@code ALOP_SENTINEL_GROUP}) with secret-leak guard</li>
 *   <li>Live Gateway Sentinel block telemetry scraped from {@code /actuator/prometheus}</li>
 * </ul>
 *
 * <p>Write operations are strictly restricted to allowlisted Sentinel rule dataIds, enforce numeric
 * bounds and secret-pattern rejection, and append immutable {@link AuditCategory#SECURITY} audit
 * records on every mutation.
 */
public class ServiceGovernanceService {

  public static final ErrorDefinition INVALID_GOVERNANCE_DATA_ID = new ErrorDefinition(
      "INVALID_GOVERNANCE_DATA_ID", 400, false, "Only allowlisted Sentinel rule dataIds may be modified");
  public static final ErrorDefinition INVALID_SENTINEL_RULE_VALUE = new ErrorDefinition(
      "INVALID_SENTINEL_RULE_VALUE", 400, false, "Invalid Sentinel rule threshold or parameter");
  public static final ErrorDefinition SENTINEL_RULE_SECRET_REJECTED = new ErrorDefinition(
      "SENTINEL_RULE_SECRET_REJECTED", 400, false, "Secret-like tokens are strictly forbidden in Nacos Sentinel rules");
  public static final ErrorDefinition SENTINEL_RULE_NOT_FOUND = new ErrorDefinition(
      "SENTINEL_RULE_NOT_FOUND", 404, false, "Target Sentinel rule resource not found");
  public static final ErrorDefinition NACOS_PUBLISH_FAILED = new ErrorDefinition(
      "NACOS_PUBLISH_FAILED", 503, true, "Failed to publish Sentinel rule update to Nacos");

  private static final Pattern FORBIDDEN_SECRET_PATTERN = Pattern.compile(
      "(password|secret|private[_-]?key|access[_-]?token|auth[_-]?token|keystore|truststore)",
      Pattern.CASE_INSENSITIVE);

  private static final Pattern GATEWAY_BLOCKED_METRIC_PATTERN = Pattern.compile(
      "^alop_sentinel_gateway_blocked_total(?:\\{[^}]*\\})?\\s+([0-9.eE+-]+)\\s*$");

  private static final List<KnownDubboContract> KNOWN_DUBBO_CONTRACTS = List.of(
      new KnownDubboContract(
          "cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService",
          "TenantInternalRpcService", "alop-tenant", 20800, "alop",
          "跨租户目录批量查询、平台运维代管会话创建/吊销与租户准入校验（IAM 消费）"),
      new KnownDubboContract(
          "cc.ivera.alop.iam.api.rpc.IamPlatformRpcService",
          "IamPlatformRpcService", "alop-iam", 20801, "alop",
          "平台级 RBAC 令牌鉴权与成员归属实时校验（Tenant 平台域消费）"),
      new KnownDubboContract(
          "cc.ivera.alop.organization.api.rpc.OrganizationDataScopeRpcService",
          "OrganizationDataScopeRpcService", "alop-organization", 20802, "alop",
          "组织树与兼职部门行级 DataScope 解析（全下游业务服务）"),
      new KnownDubboContract(
          "cc.ivera.alop.workflow.api.rpc.WorkflowApprovalRpcService",
          "WorkflowApprovalRpcService", "alop-workflow", 20804, "alop",
          "统一审批流起草/查询（工单报价、HR 请假、合同、退租结算、大额出款）"),
      new KnownDubboContract(
          "cc.ivera.alop.asset.api.rpc.AssetReservationVerifyRpcService",
          "AssetReservationVerifyRpcService", "alop-asset", 20805, "alop",
          "房源权威价目与冲突资源组校验（预订中心）"),
      new KnownDubboContract(
          "cc.ivera.alop.reservation.api.rpc.ReservationCommitRpcService",
          "ReservationCommitRpcService", "alop-reservation", 20806, "alop",
          "签约 Saga 预订提交、状态对账与失败补偿释放（合同中心）"),
      new KnownDubboContract(
          "cc.ivera.alop.crm.api.rpc.CrmInternalRpcService",
          "CrmInternalRpcService", "alop-crm", 20807, "alop",
          "客户主档与 Customer-360 商机/带看/报价聚合读取"),
      new KnownDubboContract(
          "cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService",
          "PaymentInternalRpcService", "alop-payment", 20811, "alop",
          "退款真态查单、押金出款单与 AP 提现桥接（严守 UNKNOWN 禁盲重试）"),
      new KnownDubboContract(
          "cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService",
          "FinanceInternalRpcService", "alop-finance", 20812, "alop",
          "发票额度预占/释放、退款额度预占、关单门禁与押金出款回写"),
      new KnownDubboContract(
          "cc.ivera.alop.operations.api.rpc.OperationsInternalRpcService",
          "OperationsInternalRpcService", "alop-operations", 20817, "alop",
          "工单详情与在途工单列表跨服务只读查询"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-agreement", 20808, "alop-readiness-agreement",
          "租户注销前置门禁：在途租赁/销售合同、变更与交接单清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-billing", 20809, "alop-readiness-billing",
          "租户注销前置门禁：未结清账单清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-tax", 20810, "alop-readiness-tax",
          "租户注销前置门禁：租户专属生效税率规则清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-payment", 20811, "alop-readiness-payment",
          "租户注销前置门禁：在途或 UNKNOWN 支付单/退款单清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-finance", 20812, "alop-readiness-finance",
          "租户注销前置门禁：未核销应收、在管押金、未识别收款与对账差异清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-invoice", 20813, "alop-readiness-invoice",
          "租户注销前置门禁：在途开票与红冲申请清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-ap", 20814, "alop-readiness-ap",
          "租户注销前置门禁：未结应付单与请款批次清零核验"),
      new KnownDubboContract(
          "cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService",
          "TenantTerminationReadinessRpcService", "alop-owner-settlement", 20815, "alop-readiness-owner-settlement",
          "租户注销前置门禁：生效业主托管协议与未结算批次清零核验")
  );

  private static final List<KnownSentinelRuleFile> KNOWN_SENTINEL_RULE_FILES = List.of(
      new KnownSentinelRuleFile("alop-gateway-gw-flow-rules", "GW_FLOW", "网关路由限流"),
      new KnownSentinelRuleFile("alop-gateway-degrade-rules", "DEGRADE", "网关下游熔断"),
      new KnownSentinelRuleFile("alop-finance-flow-rules", "FLOW", "财务核心流控"),
      new KnownSentinelRuleFile("alop-organization-flow-rules", "FLOW", "组织权限流控"),
      new KnownSentinelRuleFile("alop-payment-degrade-rules", "DEGRADE", "支付出款熔断")
  );

  private final String nacosBaseUrl;
  private final String nacosServerAddr;
  private final String nacosNamespace;
  private final String discoveryGroup;
  private final String sentinelGroup;
  private final String gatewayActuatorUrl;
  private final AuditLogRepository auditLogRepository;
  private final LongSupplier idGenerator;
  private final HttpClient httpClient;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public ServiceGovernanceService(
      String nacosServerAddr,
      String nacosNamespace,
      String discoveryGroup,
      String sentinelGroup,
      Clock clock) {
    this(
        nacosServerAddr,
        nacosNamespace,
        discoveryGroup,
        sentinelGroup,
        "",
        null,
        null,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
        new ObjectMapper(),
        clock);
  }

  public ServiceGovernanceService(
      String nacosServerAddr,
      String nacosNamespace,
      String discoveryGroup,
      String sentinelGroup,
      String gatewayActuatorUrl,
      AuditLogRepository auditLogRepository,
      LongSupplier idGenerator,
      Clock clock) {
    this(
        nacosServerAddr,
        nacosNamespace,
        discoveryGroup,
        sentinelGroup,
        gatewayActuatorUrl,
        auditLogRepository,
        idGenerator,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
        new ObjectMapper(),
        clock);
  }

  public ServiceGovernanceService(
      String nacosServerAddr,
      String nacosNamespace,
      String discoveryGroup,
      String sentinelGroup,
      String gatewayActuatorUrl,
      AuditLogRepository auditLogRepository,
      LongSupplier idGenerator,
      HttpClient httpClient,
      ObjectMapper objectMapper,
      Clock clock) {
    this.nacosServerAddr = (nacosServerAddr == null || nacosServerAddr.isBlank())
        ? "nacos:8848" : nacosServerAddr.trim();
    this.nacosBaseUrl = this.nacosServerAddr.startsWith("http://") || this.nacosServerAddr.startsWith("https://")
        ? trimTrailingSlash(this.nacosServerAddr)
        : "http://" + trimTrailingSlash(this.nacosServerAddr);
    this.nacosNamespace = nacosNamespace == null ? "" : nacosNamespace.trim();
    this.discoveryGroup = (discoveryGroup == null || discoveryGroup.isBlank())
        ? "ALOP_GROUP" : discoveryGroup.trim();
    this.sentinelGroup = (sentinelGroup == null || sentinelGroup.isBlank())
        ? "ALOP_SENTINEL_GROUP" : sentinelGroup.trim();
    this.gatewayActuatorUrl = (gatewayActuatorUrl == null || gatewayActuatorUrl.isBlank())
        ? "" : trimTrailingSlash(gatewayActuatorUrl.trim());
    this.auditLogRepository = auditLogRepository;
    this.idGenerator = idGenerator;
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  private record KnownDubboContract(
      String interfaceName,
      String simpleName,
      String providerService,
      int triplePort,
      String group,
      String roleSummary) {}

  private record KnownSentinelRuleFile(String dataId, String ruleCategory, String label) {}

  public record ServiceInstanceItem(
      String ip,
      int port,
      boolean healthy,
      boolean enabled,
      double weight,
      String clusterName,
      boolean mtlsSecure) {}

  public record ServiceRegistryItem(
      String serviceName,
      String groupName,
      int instanceCount,
      int healthyCount,
      boolean mtlsSecure,
      List<ServiceInstanceItem> instances) {}

  public record DubboProviderItem(
      String interfaceName,
      String simpleName,
      String providerService,
      String version,
      String group,
      int triplePort,
      int healthyInstances,
      boolean active,
      String roleSummary) {}

  public record SentinelRuleEntry(
      String resource,
      String ruleType,
      double threshold,
      int intervalSec,
      int burst,
      int timeWindowSec,
      int minRequestAmount,
      String detail) {}

  public record SentinelRuleGroupItem(
      String dataId,
      String groupName,
      String ruleCategory,
      String label,
      boolean loaded,
      boolean redactedForSecurity,
      int ruleCount,
      List<SentinelRuleEntry> entries,
      String rawJson) {}

  public record UpdateSentinelRuleCmd(
      String resource,
      double threshold,
      Integer intervalSec,
      Integer burst,
      Integer timeWindowSec,
      Integer minRequestAmount) {}

  public record GovernanceAuditItem(
      long id,
      long actorId,
      String action,
      String resourceId,
      String beforeDigest,
      String afterDigest,
      String traceId,
      boolean immutable,
      String occurredAt) {}

  public record GovernanceSnapshot(
      String checkedAt,
      String nacosServerAddr,
      String nacosNamespace,
      String discoveryGroup,
      String sentinelGroup,
      boolean nacosReachable,
      String nacosStatus,
      int registeredServiceCount,
      int healthyInstanceCount,
      int mtlsSecuredServiceCount,
      int dubboProviderCount,
      int sentinelRuleFileCount,
      int sentinelRuleTotalCount,
      long gatewaySentinelBlockedTotal,
      List<ServiceRegistryItem> services,
      List<DubboProviderItem> dubboProviders,
      List<SentinelRuleGroupItem> sentinelRuleGroups) {}

  public GovernanceSnapshot captureSnapshot() {
    String checkedAt = clock.instant().toString();
    long gatewayBlockedTotal = scrapeGatewayBlockedCount();
    boolean reachable = probeNacosReadiness();
    if (!reachable) {
      return new GovernanceSnapshot(
          checkedAt, nacosServerAddr, nacosNamespace, discoveryGroup, sentinelGroup,
          false, "UNREACHABLE", 0, 0, 0, 0, 0, 0, gatewayBlockedTotal,
          List.of(), buildInactiveDubboList(), List.of());
    }

    List<ServiceRegistryItem> services = fetchDiscoveryServices();
    int totalHealthy = 0;
    int mtlsCount = 0;
    for (ServiceRegistryItem s : services) {
      totalHealthy += s.healthyCount();
      if (s.mtlsSecure()) {
        mtlsCount++;
      }
    }

    List<DubboProviderItem> dubboProviders = fetchDubboProviders();
    int activeDubboCount = (int) dubboProviders.stream().filter(DubboProviderItem::active).count();

    List<SentinelRuleGroupItem> ruleGroups = fetchSentinelRules(null);
    int loadedFiles = (int) ruleGroups.stream().filter(SentinelRuleGroupItem::loaded).count();
    int totalRules = ruleGroups.stream().mapToInt(SentinelRuleGroupItem::ruleCount).sum();

    return new GovernanceSnapshot(
        checkedAt,
        nacosServerAddr,
        nacosNamespace,
        discoveryGroup,
        sentinelGroup,
        true,
        "UP",
        services.size(),
        totalHealthy,
        mtlsCount,
        activeDubboCount,
        loadedFiles,
        totalRules,
        gatewayBlockedTotal,
        services,
        dubboProviders,
        ruleGroups);
  }

  public List<SentinelRuleGroupItem> fetchSentinelRules(String filterDataId) {
    List<SentinelRuleGroupItem> results = new ArrayList<>();
    for (KnownSentinelRuleFile meta : KNOWN_SENTINEL_RULE_FILES) {
      if (filterDataId != null && !filterDataId.isBlank() && !meta.dataId().equals(filterDataId.trim())) {
        continue;
      }
      results.add(fetchSingleSentinelRuleGroup(meta));
    }
    return results;
  }

  public List<GovernanceAuditItem> listGovernanceAuditLogs(long tenantId, int limit) {
    if (auditLogRepository == null || tenantId <= 0) {
      return List.of();
    }
    int capped = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 200));
    return auditLogRepository.listByTenant(tenantId, AuditCategory.SECURITY).stream()
        .filter(e -> "SENTINEL_RULE".equals(e.resourceType()))
        .sorted(Comparator.comparing(AuditEntry::occurredAt).reversed())
        .limit(capped)
        .map(e -> new GovernanceAuditItem(
            e.id(),
            e.actorId(),
            e.action(),
            e.resourceId(),
            e.beforeDigest() == null ? "" : e.beforeDigest(),
            e.afterDigest() == null ? "" : e.afterDigest(),
            e.traceId() == null ? "" : e.traceId(),
            e.immutable(),
            e.occurredAt().toString()))
        .toList();
  }

  /**
   * Updates a single rule's numeric thresholds inside an allowlisted non-secret Sentinel JSON
   * rule group in Nacos, validating numeric bounds and secret-pattern safety, and recording an
   * immutable {@link AuditCategory#SECURITY} audit entry.
   */
  public SentinelRuleGroupItem updateSentinelRuleThreshold(
      long tenantId,
      long actorId,
      String traceId,
      String dataId,
      UpdateSentinelRuleCmd cmd) {
    if (dataId == null || dataId.isBlank()) {
      throw new BusinessException(INVALID_GOVERNANCE_DATA_ID);
    }
    KnownSentinelRuleFile meta = KNOWN_SENTINEL_RULE_FILES.stream()
        .filter(f -> f.dataId().equals(dataId.trim()))
        .findFirst()
        .orElseThrow(() -> new BusinessException(INVALID_GOVERNANCE_DATA_ID));

    if (cmd == null || cmd.resource() == null || cmd.resource().isBlank()) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }
    String targetResource = cmd.resource().trim();
    if (FORBIDDEN_SECRET_PATTERN.matcher(targetResource).find()) {
      throw new BusinessException(SENTINEL_RULE_SECRET_REJECTED);
    }
    if (Double.isNaN(cmd.threshold()) || Double.isInfinite(cmd.threshold()) || cmd.threshold() <= 0.0) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }
    if (cmd.intervalSec() != null && (cmd.intervalSec() < 1 || cmd.intervalSec() > 3600)) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }
    if (cmd.burst() != null && (cmd.burst() < 0 || cmd.burst() > 100000)) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }
    if (cmd.timeWindowSec() != null && (cmd.timeWindowSec() < 1 || cmd.timeWindowSec() > 3600)) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }
    if (cmd.minRequestAmount() != null && (cmd.minRequestAmount() < 1 || cmd.minRequestAmount() > 100000)) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }

    FetchedRuleGroup fetched = fetchSingleSentinelRuleGroupWithMd5(meta);
    SentinelRuleGroupItem current = fetched.group();
    if (!current.loaded() || current.redactedForSecurity()) {
      throw new BusinessException(SENTINEL_RULE_NOT_FOUND);
    }

    String beforeSummary = "";
    String afterSummary = "";
    String updatedJson;
    try {
      JsonNode parsed = objectMapper.readTree(current.rawJson());
      if (!(parsed instanceof ArrayNode arr)) {
        throw new BusinessException(SENTINEL_RULE_NOT_FOUND);
      }
      boolean matched = false;
      for (JsonNode n : arr) {
        if (n instanceof ObjectNode obj && targetResource.equals(obj.path("resource").asText(""))) {
          beforeSummary = summarizeRuleNode(meta.ruleCategory(), obj);
          if ("GW_FLOW".equals(meta.ruleCategory()) || "FLOW".equals(meta.ruleCategory())) {
            obj.put("count", Math.round(cmd.threshold()));
            if ("GW_FLOW".equals(meta.ruleCategory())) {
              if (cmd.intervalSec() != null) {
                obj.put("intervalSec", cmd.intervalSec());
              }
              if (cmd.burst() != null) {
                obj.put("burst", cmd.burst());
              }
            }
          } else if ("DEGRADE".equals(meta.ruleCategory())) {
            obj.put("count", cmd.threshold());
            if (cmd.timeWindowSec() != null) {
              obj.put("timeWindow", cmd.timeWindowSec());
            }
            if (cmd.minRequestAmount() != null) {
              obj.put("minRequestAmount", cmd.minRequestAmount());
            }
          }
          afterSummary = summarizeRuleNode(meta.ruleCategory(), obj);
          matched = true;
          break;
        }
      }
      if (!matched) {
        throw new BusinessException(SENTINEL_RULE_NOT_FOUND);
      }
      updatedJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(arr);
    } catch (BusinessException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new BusinessException(INVALID_SENTINEL_RULE_VALUE);
    }

    if (FORBIDDEN_SECRET_PATTERN.matcher(updatedJson).find()) {
      throw new BusinessException(SENTINEL_RULE_SECRET_REJECTED);
    }

    PublishOutcome outcome = publishConfigToNacosCas(meta.dataId(), updatedJson, fetched.casMd5());
    if (outcome == PublishOutcome.CAS_CONFLICT) {
      throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
    }
    if (outcome != PublishOutcome.PUBLISHED) {
      throw new BusinessException(NACOS_PUBLISH_FAILED);
    }

    appendAuditIfAvailable(tenantId, actorId, traceId, meta.dataId(), targetResource, beforeSummary, afterSummary);
    return fetchSingleSentinelRuleGroup(meta);
  }

  private void appendAuditIfAvailable(
      long tenantId, long actorId, String traceId, String dataId, String resource,
      String beforeDigest, String afterDigest) {
    if (auditLogRepository == null || idGenerator == null || tenantId <= 0) {
      return;
    }
    try {
      AuditEntry entry = AuditEntry.create(
          idGenerator.getAsLong(),
          tenantId,
          actorId,
          AuditCategory.SECURITY,
          "SENTINEL_RULE_UPDATED",
          "SENTINEL_RULE",
          dataId + ":" + resource,
          truncate(beforeDigest, 250),
          truncate(afterDigest, 250),
          traceId,
          true,
          clock.instant());
      auditLogRepository.append(entry);
    } catch (RuntimeException ignored) {
      // Best-effort audit persistence should not undo an already-published Nacos rule update
    }
  }

  private enum PublishOutcome {
    PUBLISHED,
    CAS_CONFLICT,
    FAILED
  }

  private record FetchedRuleGroup(SentinelRuleGroupItem group, String casMd5) {}

  private PublishOutcome publishConfigToNacosCas(String dataId, String content, String casMd5) {
    try {
      StringBuilder form = new StringBuilder();
      form.append("dataId=").append(enc(dataId))
          .append("&group=").append(enc(sentinelGroup))
          .append("&content=").append(enc(content))
          .append("&type=json");
      if (casMd5 != null && !casMd5.isBlank()) {
        form.append("&casMd5=").append(enc(casMd5));
      }
      if (!nacosNamespace.isEmpty() && !"public".equalsIgnoreCase(nacosNamespace)) {
        form.append("&tenant=").append(enc(nacosNamespace));
      }
      HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(nacosBaseUrl + "/nacos/v1/cs/configs"))
          .timeout(Duration.ofSeconds(4))
          .header("Content-Type", "application/x-www-form-urlencoded");
      if (casMd5 != null && !casMd5.isBlank()) {
        reqBuilder.header("casMd5", casMd5);
      }
      HttpResponse<String> resp = httpClient.send(
          reqBuilder.POST(HttpRequest.BodyPublishers.ofString(form.toString(), StandardCharsets.UTF_8)).build(),
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp == null) {
        return PublishOutcome.FAILED;
      }
      String body = resp.body() == null ? "" : resp.body().trim();
      if (resp.statusCode() == 409
          || (resp.statusCode() == 200 && "false".equalsIgnoreCase(body))
          || body.toLowerCase().contains("cas")
          || body.toLowerCase().contains("md5")) {
        return PublishOutcome.CAS_CONFLICT;
      }
      return resp.statusCode() == 200 && "true".equalsIgnoreCase(body)
          ? PublishOutcome.PUBLISHED
          : PublishOutcome.FAILED;
    } catch (Exception ex) {
      return PublishOutcome.FAILED;
    }
  }

  private long scrapeGatewayBlockedCount() {
    if (gatewayActuatorUrl.isEmpty()) {
      return 0L;
    }
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(gatewayActuatorUrl + "/actuator/prometheus"))
          .timeout(Duration.ofMillis(1500))
          .GET()
          .build();
      HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp == null || resp.statusCode() != 200 || resp.body() == null) {
        return 0L;
      }
      double sum = 0.0;
      for (String line : resp.body().split("\\r?\\n")) {
        if (!line.startsWith("alop_sentinel_gateway_blocked_total")) {
          continue;
        }
        Matcher m = GATEWAY_BLOCKED_METRIC_PATTERN.matcher(line);
        if (m.matches()) {
          sum += Double.parseDouble(m.group(1));
        }
      }
      return Math.round(sum);
    } catch (Exception ex) {
      return 0L;
    }
  }

  private boolean probeNacosReadiness() {
    try {
      HttpResponse<String> resp = get(nacosBaseUrl + "/nacos/v1/console/health/readiness");
      return resp != null && resp.statusCode() == 200
          && resp.body() != null && resp.body().contains("OK");
    } catch (Exception ex) {
      return false;
    }
  }

  private List<ServiceRegistryItem> fetchDiscoveryServices() {
    List<String> names = fetchServiceNames(discoveryGroup);
    List<ServiceRegistryItem> items = new ArrayList<>();
    for (String svcName : names) {
      List<ServiceInstanceItem> instances = fetchInstances(svcName, discoveryGroup);
      int healthyCount = (int) instances.stream().filter(ServiceInstanceItem::healthy).count();
      boolean mtlsSecure = instances.stream().anyMatch(ServiceInstanceItem::mtlsSecure);
      items.add(new ServiceRegistryItem(
          svcName, discoveryGroup, instances.size(), healthyCount, mtlsSecure, instances));
    }
    items.sort(Comparator.comparing(ServiceRegistryItem::serviceName));
    return items;
  }

  private List<DubboProviderItem> fetchDubboProviders() {
    List<String> defaultNames = fetchServiceNames("DEFAULT_GROUP");
    Map<String, String> registeredByIfaceAndGroup = new LinkedHashMap<>();
    for (String dom : defaultNames) {
      if (dom.startsWith("providers:")) {
        String[] parts = dom.split(":", -1);
        if (parts.length >= 2 && !parts[1].isBlank()) {
          String grp = (parts.length >= 4 && !parts[3].isBlank()) ? parts[3] : "alop";
          registeredByIfaceAndGroup.put(parts[1] + ":" + grp, dom);
        }
      }
    }

    List<DubboProviderItem> items = new ArrayList<>();
    for (KnownDubboContract c : KNOWN_DUBBO_CONTRACTS) {
      String matchedDom = registeredByIfaceAndGroup.get(c.interfaceName() + ":" + c.group());
      int healthy = 0;
      if (matchedDom != null) {
        List<ServiceInstanceItem> insts = fetchInstances(matchedDom, "DEFAULT_GROUP");
        healthy = (int) insts.stream().filter(ServiceInstanceItem::healthy).count();
      } else if (registeredByIfaceAndGroup.isEmpty() && defaultNames.contains(c.providerService())) {
        List<ServiceInstanceItem> insts = fetchInstances(c.providerService(), "DEFAULT_GROUP");
        healthy = (int) insts.stream().filter(ServiceInstanceItem::healthy).count();
      }
      items.add(new DubboProviderItem(
          c.interfaceName(),
          c.simpleName(),
          c.providerService(),
          "1.0.0",
          c.group(),
          c.triplePort(),
          healthy,
          healthy > 0,
          c.roleSummary()));
    }
    return items;
  }

  private List<DubboProviderItem> buildInactiveDubboList() {
    List<DubboProviderItem> items = new ArrayList<>();
    for (KnownDubboContract c : KNOWN_DUBBO_CONTRACTS) {
      items.add(new DubboProviderItem(
          c.interfaceName(), c.simpleName(), c.providerService(),
          "1.0.0", c.group(), c.triplePort(), 0, false, c.roleSummary()));
    }
    return items;
  }

  private SentinelRuleGroupItem fetchSingleSentinelRuleGroup(KnownSentinelRuleFile meta) {
    return fetchSingleSentinelRuleGroupWithMd5(meta).group();
  }

  private FetchedRuleGroup fetchSingleSentinelRuleGroupWithMd5(KnownSentinelRuleFile meta) {
    StringBuilder url = new StringBuilder(nacosBaseUrl)
        .append("/nacos/v1/cs/configs?dataId=").append(enc(meta.dataId()))
        .append("&group=").append(enc(sentinelGroup));
    if (!nacosNamespace.isEmpty() && !"public".equalsIgnoreCase(nacosNamespace)) {
      url.append("&tenant=").append(enc(nacosNamespace));
    }
    HttpResponse<String> resp = get(url.toString());
    if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
      return new FetchedRuleGroup(
          new SentinelRuleGroupItem(
              meta.dataId(), sentinelGroup, meta.ruleCategory(), meta.label(),
              false, false, 0, List.of(), "[]"),
          null);
    }
    String rawBody = resp.body();
    String casMd5 = resp.headers().firstValue("Content-MD5")
        .filter(s -> !s.isBlank())
        .orElseGet(() -> md5Hex(rawBody));
    String raw = rawBody.trim();
    if (FORBIDDEN_SECRET_PATTERN.matcher(raw).find()) {
      return new FetchedRuleGroup(
          new SentinelRuleGroupItem(
              meta.dataId(), sentinelGroup, meta.ruleCategory(), meta.label(),
              false, true, 0, List.of(), "[]"),
          casMd5);
    }
    List<SentinelRuleEntry> entries = parseRuleEntries(meta.ruleCategory(), raw);
    return new FetchedRuleGroup(
        new SentinelRuleGroupItem(
            meta.dataId(), sentinelGroup, meta.ruleCategory(), meta.label(),
            true, false, entries.size(), entries, raw),
        casMd5);
  }

  private static String md5Hex(String raw) {
    try {
      MessageDigest md = MessageDigest.getInstance("MD5");
      return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("MD5 unavailable", ex);
    }
  }

  private List<SentinelRuleEntry> parseRuleEntries(String category, String rawJson) {
    List<SentinelRuleEntry> list = new ArrayList<>();
    try {
      JsonNode root = objectMapper.readTree(rawJson);
      if (!root.isArray()) {
        return list;
      }
      for (JsonNode n : root) {
        String resource = n.path("resource").asText("");
        double count = n.path("count").asDouble(0.0);
        int intervalSec = n.path("intervalSec").asInt(1);
        int burst = n.path("burst").asInt(0);
        int timeWindow = n.path("timeWindow").asInt(0);
        int minReq = n.path("minRequestAmount").asInt(5);
        int grade = n.path("grade").asInt(1);
        String detail;
        if ("GW_FLOW".equals(category)) {
          detail = String.format("QPS %.0f/%ds · 突发缓冲 %d", count, intervalSec, burst);
        } else if ("DEGRADE".equals(category)) {
          String gradeLabel = grade == 0 ? "慢调用比例" : (grade == 1 ? "异常比例" : "异常数");
          detail = String.format("%s 阈值 %.2f · 熔断窗口 %ds · 最小样本 %d", gradeLabel, count, timeWindow, minReq);
        } else {
          detail = String.format("单机 QPS 阈值 %.0f · 快速失败", count);
        }
        list.add(new SentinelRuleEntry(resource, category, count, intervalSec, burst, timeWindow, minReq, detail));
      }
    } catch (Exception ignored) {
      return List.of();
    }
    return list;
  }

  private static String summarizeRuleNode(String category, ObjectNode obj) {
    if ("GW_FLOW".equals(category)) {
      return "count=" + obj.path("count").asText()
          + ",intervalSec=" + obj.path("intervalSec").asText()
          + ",burst=" + obj.path("burst").asText();
    }
    if ("DEGRADE".equals(category)) {
      return "count=" + obj.path("count").asText()
          + ",timeWindow=" + obj.path("timeWindow").asText()
          + ",minRequestAmount=" + obj.path("minRequestAmount").asText();
    }
    return "count=" + obj.path("count").asText();
  }

  private List<String> fetchServiceNames(String groupName) {
    StringBuilder url = new StringBuilder(nacosBaseUrl)
        .append("/nacos/v1/ns/service/list?pageNo=1&pageSize=100&groupName=").append(enc(groupName));
    if (!nacosNamespace.isEmpty() && !"public".equalsIgnoreCase(nacosNamespace)) {
      url.append("&namespaceId=").append(enc(nacosNamespace));
    }
    HttpResponse<String> resp = get(url.toString());
    if (resp == null || resp.statusCode() != 200 || resp.body() == null) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    try {
      JsonNode root = objectMapper.readTree(resp.body());
      JsonNode doms = root.path("doms");
      if (doms.isArray()) {
        for (JsonNode d : doms) {
          String v = d.asText("");
          if (!v.isBlank()) {
            out.add(v);
          }
        }
      }
    } catch (Exception ignored) {
      return List.of();
    }
    return out;
  }

  private List<ServiceInstanceItem> fetchInstances(String serviceName, String groupName) {
    StringBuilder url = new StringBuilder(nacosBaseUrl)
        .append("/nacos/v1/ns/instance/list?serviceName=").append(enc(serviceName))
        .append("&groupName=").append(enc(groupName));
    if (!nacosNamespace.isEmpty() && !"public".equalsIgnoreCase(nacosNamespace)) {
      url.append("&namespaceId=").append(enc(nacosNamespace));
    }
    HttpResponse<String> resp = get(url.toString());
    if (resp == null || resp.statusCode() != 200 || resp.body() == null) {
      return List.of();
    }
    List<ServiceInstanceItem> list = new ArrayList<>();
    try {
      JsonNode hosts = objectMapper.readTree(resp.body()).path("hosts");
      if (hosts.isArray()) {
        for (JsonNode h : hosts) {
          String ip = h.path("ip").asText("");
          int port = h.path("port").asInt(0);
          boolean healthy = h.path("healthy").asBoolean(false);
          boolean enabled = h.path("enabled").asBoolean(true);
          double weight = h.path("weight").asDouble(1.0);
          String cluster = h.path("clusterName").asText("DEFAULT");
          boolean secure = "true".equalsIgnoreCase(h.path("metadata").path("secure").asText(""));
          list.add(new ServiceInstanceItem(ip, port, healthy, enabled, weight, cluster, secure));
        }
      }
    } catch (Exception ignored) {
      return List.of();
    }
    return list;
  }

  private HttpResponse<String> get(String url) {
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(4))
          .GET()
          .build();
      return httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (Exception ex) {
      return null;
    }
  }

  private static String enc(String v) {
    return URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8);
  }

  private static String trimTrailingSlash(String s) {
    return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
  }

  private static String truncate(String s, int max) {
    if (s == null) return "";
    return s.length() <= max ? s : s.substring(0, max);
  }
}
