package cc.ivera.alop.infra.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.infra.api.enums.AuditCategory;
import cc.ivera.alop.infra.domain.audit.AuditEntry;
import cc.ivera.alop.infra.infrastructure.persistence.repository.InMemoryAuditLogRepository;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ServiceGovernanceServiceTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC);

  @Test
  void capturesNacosTopologyMetricsDubboProvidersAndRedactsSecretLikeRules() throws Exception {
    AtomicReference<String> gwFlowStore = new AtomicReference<>(
        "[{\"resource\":\"alop-asset\",\"resourceMode\":0,\"grade\":1,\"count\":300,\"intervalSec\":1,\"burst\":60}]");
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/nacos/v1/console/health/readiness", ex -> writeJson(ex, 200, "OK"));
    server.createContext("/nacos/v1/ns/service/list", ex -> {
      String q = ex.getRequestURI().getQuery();
      if (q != null && q.contains("groupName=ALOP_GROUP")) {
        writeJson(ex, 200, "{\"count\":2,\"doms\":[\"alop-iam\",\"alop-finance\"]}");
      } else {
        writeJson(ex, 200, "{\"count\":2,\"doms\":[\"alop-finance\",\"providers:cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService:1.0.0:alop\"]}");
      }
    });
    server.createContext("/nacos/v1/ns/instance/list", ex -> {
      String q = ex.getRequestURI().getQuery();
      if (q != null && q.contains("serviceName=alop-iam")) {
        writeJson(ex, 200, "{\"hosts\":[{\"ip\":\"alop-iam\",\"port\":48101,\"healthy\":true,\"enabled\":true,\"weight\":1.0,\"clusterName\":\"DEFAULT\",\"metadata\":{\"secure\":\"true\"}}]}");
      } else if (q != null && q.contains("FinanceInternalRpcService")) {
        writeJson(ex, 200, "{\"hosts\":[{\"ip\":\"172.23.0.12\",\"port\":20812,\"healthy\":true,\"enabled\":true,\"weight\":1.0,\"clusterName\":\"DEFAULT\",\"metadata\":{}}]}");
      } else {
        writeJson(ex, 200, "{\"hosts\":[{\"ip\":\"172.23.0.12\",\"port\":48112,\"healthy\":true,\"enabled\":true,\"weight\":1.0,\"clusterName\":\"DEFAULT\",\"metadata\":{}}]}");
      }
    });
    server.createContext("/nacos/v1/cs/configs", ex -> {
      if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        for (String pair : body.split("&")) {
          String[] kv = pair.split("=", 2);
          if (kv.length == 2 && "content".equals(kv[0])) {
            gwFlowStore.set(URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
          }
        }
        writeJson(ex, 200, "true");
        return;
      }
      String q = ex.getRequestURI().getQuery();
      if (q != null && q.contains("dataId=alop-gateway-gw-flow-rules")) {
        writeJson(ex, 200, gwFlowStore.get());
      } else if (q != null && q.contains("dataId=alop-payment-degrade-rules")) {
        writeJson(ex, 200, "[{\"resource\":\"alop-payment\",\"secret\":\"leak-test\"}]");
      } else {
        writeJson(ex, 404, "config data not exist");
      }
    });
    server.createContext("/actuator/prometheus", ex -> writeJson(ex, 200,
        "# HELP alop_sentinel_gateway_blocked_total blocks\n"
            + "alop_sentinel_gateway_blocked_total{kind=\"flow\",path=\"/api/a\"} 4.0\n"
            + "alop_sentinel_gateway_blocked_total{kind=\"degrade\",path=\"/api/b\"} 3.0\n"));
    server.start();
    try {
      String addr = "127.0.0.1:" + server.getAddress().getPort();
      InMemoryAuditLogRepository auditRepo = new InMemoryAuditLogRepository();
      AtomicLong ids = new AtomicLong(5000L);
      ServiceGovernanceService svc = new ServiceGovernanceService(
          addr, "alop", "ALOP_GROUP", "ALOP_SENTINEL_GROUP",
          "http://" + addr, auditRepo, ids::incrementAndGet, FIXED_CLOCK);

      ServiceGovernanceService.GovernanceSnapshot snap = svc.captureSnapshot();
      assertTrue(snap.nacosReachable());
      assertEquals("UP", snap.nacosStatus());
      assertEquals(2, snap.registeredServiceCount());
      assertEquals(2, snap.healthyInstanceCount());
      assertEquals(1, snap.mtlsSecuredServiceCount());
      assertEquals(1, snap.dubboProviderCount());
      assertEquals(1, snap.sentinelRuleFileCount());
      assertEquals(1, snap.sentinelRuleTotalCount());
      assertEquals(7L, snap.gatewaySentinelBlockedTotal());

      // Update allowlisted gw-flow threshold & assert immutable SECURITY audit entry
      ServiceGovernanceService.SentinelRuleGroupItem updated = svc.updateSentinelRuleThreshold(
          100L, 1001L, "trace-gov-1", "alop-gateway-gw-flow-rules",
          new ServiceGovernanceService.UpdateSentinelRuleCmd("alop-asset", 450, 1, 90, null, null));
      assertEquals(450.0, updated.entries().get(0).threshold());
      assertEquals(90, updated.entries().get(0).burst());
      List<AuditEntry> audits = auditRepo.listByTenant(100L, AuditCategory.SECURITY);
      assertEquals(1, audits.size());
      assertEquals("SENTINEL_RULE_UPDATED", audits.get(0).action());
      assertTrue(audits.get(0).immutable());
      assertTrue(audits.get(0).afterDigest().contains("count=450"));

      List<ServiceGovernanceService.GovernanceAuditItem> govAudits = svc.listGovernanceAuditLogs(100L, 20);
      assertEquals(1, govAudits.size());
      assertEquals("alop-gateway-gw-flow-rules:alop-asset", govAudits.get(0).resourceId());
      assertEquals("trace-gov-1", govAudits.get(0).traceId());
      assertTrue(govAudits.get(0).immutable());

      // Reject non-allowlisted dataId, invalid threshold, and secret-like resource
      BusinessException badId = assertThrows(BusinessException.class, () ->
          svc.updateSentinelRuleThreshold(100L, 1001L, "t2", "arbitrary-secret-config",
              new ServiceGovernanceService.UpdateSentinelRuleCmd("alop-asset", 10, 1, 0, null, null)));
      assertEquals(ServiceGovernanceService.INVALID_GOVERNANCE_DATA_ID.code(), badId.error().code());

      BusinessException badVal = assertThrows(BusinessException.class, () ->
          svc.updateSentinelRuleThreshold(100L, 1001L, "t3", "alop-gateway-gw-flow-rules",
              new ServiceGovernanceService.UpdateSentinelRuleCmd("alop-asset", 0, 1, 0, null, null)));
      assertEquals(ServiceGovernanceService.INVALID_SENTINEL_RULE_VALUE.code(), badVal.error().code());

      BusinessException secretRes = assertThrows(BusinessException.class, () ->
          svc.updateSentinelRuleThreshold(100L, 1001L, "t4", "alop-gateway-gw-flow-rules",
              new ServiceGovernanceService.UpdateSentinelRuleCmd("db_password_rule", 10, 1, 0, null, null)));
      assertEquals(ServiceGovernanceService.SENTINEL_RULE_SECRET_REJECTED.code(), secretRes.error().code());

      ServiceGovernanceService.SentinelRuleGroupItem payDegrade = snap.sentinelRuleGroups().stream()
          .filter(r -> "alop-payment-degrade-rules".equals(r.dataId())).findFirst().orElseThrow();
      assertFalse(payDegrade.loaded());
      assertTrue(payDegrade.redactedForSecurity());
      assertEquals("[]", payDegrade.rawJson());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void failsClosedWhenNacosIsUnreachable() {
    ServiceGovernanceService svc = new ServiceGovernanceService(
        "127.0.0.1:1", "alop", "ALOP_GROUP", "ALOP_SENTINEL_GROUP", FIXED_CLOCK);
    ServiceGovernanceService.GovernanceSnapshot snap = svc.captureSnapshot();
    assertFalse(snap.nacosReachable());
    assertEquals("UNREACHABLE", snap.nacosStatus());
    assertEquals(0, snap.registeredServiceCount());
    assertEquals(0L, snap.gatewaySentinelBlockedTotal());
    assertEquals(18, snap.dubboProviders().size());
    assertTrue(snap.dubboProviders().stream().noneMatch(ServiceGovernanceService.DubboProviderItem::active));
  }

  private static void writeJson(com.sun.net.httpserver.HttpExchange ex, int status, String body)
      throws java.io.IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
    ex.sendResponseHeaders(status, bytes.length);
    try (OutputStream os = ex.getResponseBody()) {
      os.write(bytes);
    }
  }
}
