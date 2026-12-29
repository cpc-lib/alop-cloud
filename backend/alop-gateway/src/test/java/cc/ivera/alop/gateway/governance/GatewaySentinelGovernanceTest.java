package cc.ivera.alop.gateway.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.csp.sentinel.slots.block.authority.AuthorityException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.server.EntityResponse;
import org.springframework.web.reactive.function.server.ServerResponse;

class GatewaySentinelGovernanceTest {

  @AfterEach
  void tearDown() {
    GatewayRuleManager.loadRules(Set.of());
    GatewayCallbackManager.resetBlockHandler();
  }

  @Test
  void blockHandlerReturnsStandardAlopEnvelopesAndRecordsMetrics() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    GatewaySentinelBlockRequestHandler handler = new GatewaySentinelBlockRequestHandler(registry);

    MockServerWebExchange flowEx = MockServerWebExchange.from(
        MockServerHttpRequest.post("/api/admin/v1/auth/login")
            .header("X-Trace-Id", "trace-gw-flow-1")
            .build());
    ServerResponse flowResp = handler.handleRequest(flowEx, new FlowException("alop-iam-auth-public")).block();
    assertNotNull(flowResp);
    assertEquals(429, flowResp.statusCode().value());
    assertEquals("trace-gw-flow-1", flowResp.headers().getFirst("X-Trace-Id"));
    ApiEnvelope<?> flowBody = (ApiEnvelope<?>) ((EntityResponse<?>) flowResp).entity();
    assertEquals(CommonErrors.RATE_LIMITED.code(), flowBody.code());
    assertEquals("trace-gw-flow-1", flowBody.traceId());

    MockServerWebExchange degradeEx = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/payments").build());
    ServerResponse degradeResp = handler.handleRequest(degradeEx, new DegradeException("alop-payment")).block();
    assertNotNull(degradeResp);
    assertEquals(503, degradeResp.statusCode().value());
    ApiEnvelope<?> degradeBody = (ApiEnvelope<?>) ((EntityResponse<?>) degradeResp).entity();
    assertEquals(CommonErrors.SERVICE_DEGRADED.code(), degradeBody.code());

    MockServerWebExchange authEx = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/platform/v1/tenants").build());
    ServerResponse authResp = handler.handleRequest(authEx, new AuthorityException("deny")).block();
    assertNotNull(authResp);
    assertEquals(403, authResp.statusCode().value());
    ApiEnvelope<?> authBody = (ApiEnvelope<?>) ((EntityResponse<?>) authResp).entity();
    assertEquals("SENTINEL_AUTHORITY_DENIED", authBody.code());

    assertEquals(1.0, registry.counter("alop.sentinel.gateway.blocked",
        "kind", "flow", "path", "/api/admin/v1/auth/login").count());
    assertEquals(1.0, registry.counter("alop.sentinel.gateway.blocked",
        "kind", "degrade", "path", "/api/admin/v1/payments").count());
    assertEquals(1.0, registry.counter("alop.sentinel.gateway.blocked",
        "kind", "authority", "path", "/api/platform/v1/tenants").count());
  }

  @Test
  void configurationRegistersBlockHandlerAndBaselineGatewayRules() {
    GatewaySentinelConfiguration config = new GatewaySentinelConfiguration();
    GatewaySentinelBlockRequestHandler handler = new GatewaySentinelBlockRequestHandler(new SimpleMeterRegistry());
    config.gatewaySentinelBootstrap(handler, true, true).afterSingletonsInstantiated();

    assertSame(handler, GatewayCallbackManager.getBlockHandler());
    assertTrue(GatewayRuleManager.getRules().size() >= 5);
    assertTrue(GatewayRuleManager.getRules().stream().anyMatch(r -> "alop-iam-auth-public".equals(r.getResource())));
    assertTrue(GatewayRuleManager.getRules().stream().anyMatch(r -> "alop-payment".equals(r.getResource())));
  }

  @Test
  void nacosProfileEnablesDiscoveryMtlsBundleAndSentinelDatasourcesWithoutNacosConfig() throws Exception {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    List<PropertySource<?>> sources = loader.load("application-nacos", new ClassPathResource("application-nacos.yml"));
    StandardEnvironment env = new StandardEnvironment();
    for (PropertySource<?> ps : sources) {
      env.getPropertySources().addLast(ps);
    }

    assertEquals("true", env.getProperty("spring.cloud.nacos.discovery.enabled"));
    assertEquals("false", env.getProperty("spring.cloud.nacos.config.enabled"));
    assertEquals("iam-client", env.getProperty("spring.cloud.gateway.server.webflux.httpclient.ssl.ssl-bundle"));
    assertEquals("gw-flow", env.getProperty("spring.cloud.sentinel.datasource.gw-flow.nacos.rule-type"));
    assertEquals("degrade", env.getProperty("spring.cloud.sentinel.datasource.degrade.nacos.rule-type"));
  }
}
