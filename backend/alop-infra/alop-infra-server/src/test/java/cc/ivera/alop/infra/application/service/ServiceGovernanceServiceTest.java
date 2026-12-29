package cc.ivera.alop.infra.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ServiceGovernanceServiceTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC);

  @Test
  void capturesNacosTopologyDubboProvidersAndRedactsSecretLikeRules() throws Exception {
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
      String q = ex.getRequestURI().getQuery();
      if (q != null && q.contains("dataId=alop-gateway-gw-flow-rules")) {
        writeJson(ex, 200, "[{\"resource\":\"alop-asset\",\"count\":300,\"intervalSec\":1,\"burst\":60}]");
      } else if (q != null && q.contains("dataId=alop-payment-degrade-rules")) {
        writeJson(ex, 200, "[{\"resource\":\"alop-payment\",\"secret\":\"leak-test\"}]");
      } else {
        writeJson(ex, 404, "config data not exist");
      }
    });
    server.start();
    try {
      String addr = "127.0.0.1:" + server.getAddress().getPort();
      ServiceGovernanceService svc = new ServiceGovernanceService(
          addr, "alop", "ALOP_GROUP", "ALOP_SENTINEL_GROUP", FIXED_CLOCK);

      ServiceGovernanceService.GovernanceSnapshot snap = svc.captureSnapshot();
      assertTrue(snap.nacosReachable());
      assertEquals("UP", snap.nacosStatus());
      assertEquals(2, snap.registeredServiceCount());
      assertEquals(2, snap.healthyInstanceCount());
      assertEquals(1, snap.mtlsSecuredServiceCount());
      assertEquals(1, snap.dubboProviderCount());
      assertEquals(1, snap.sentinelRuleFileCount());
      assertEquals(1, snap.sentinelRuleTotalCount());

      ServiceGovernanceService.ServiceRegistryItem iam = snap.services().stream()
          .filter(s -> "alop-iam".equals(s.serviceName())).findFirst().orElseThrow();
      assertTrue(iam.mtlsSecure());

      ServiceGovernanceService.DubboProviderItem finRpc = snap.dubboProviders().stream()
          .filter(d -> "FinanceInternalRpcService".equals(d.simpleName())).findFirst().orElseThrow();
      assertTrue(finRpc.active());
      assertEquals(20812, finRpc.triplePort());

      List<ServiceGovernanceService.SentinelRuleGroupItem> rules = snap.sentinelRuleGroups();
      ServiceGovernanceService.SentinelRuleGroupItem gwFlow = rules.stream()
          .filter(r -> "alop-gateway-gw-flow-rules".equals(r.dataId())).findFirst().orElseThrow();
      assertTrue(gwFlow.loaded());
      assertEquals(1, gwFlow.ruleCount());
      assertEquals("alop-asset", gwFlow.entries().get(0).resource());

      ServiceGovernanceService.SentinelRuleGroupItem payDegrade = rules.stream()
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
    assertEquals(6, snap.dubboProviders().size());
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
