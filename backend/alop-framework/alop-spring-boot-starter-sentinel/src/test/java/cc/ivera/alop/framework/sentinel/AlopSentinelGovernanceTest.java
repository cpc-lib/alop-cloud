package cc.ivera.alop.framework.sentinel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alibaba.csp.sentinel.slots.block.authority.AuthorityException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AlopSentinelGovernanceTest {

  @AfterEach
  void tearDown() {
    FlowRuleManager.loadRules(List.of());
    DegradeRuleManager.loadRules(List.of());
  }

  @Test
  void blockHandlerMapsFlowDegradeAndAuthorityToFailClosedEnvelopeAndRecordsMetrics() throws Exception {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    AlopSentinelBlockExceptionHandler handler =
        new AlopSentinelBlockExceptionHandler("alop-finance", registry);

    MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/admin/v1/finance/allocations");
    req.addHeader("X-Trace-Id", "trace-sentinel-1");

    MockHttpServletResponse flowResp = new MockHttpServletResponse();
    handler.handle(req, flowResp, "/api/admin/v1/finance/allocations", new FlowException("qps"));
    assertEquals(429, flowResp.getStatus());
    assertEquals("trace-sentinel-1", flowResp.getHeader("X-Trace-Id"));
    assertTrue(flowResp.getContentAsString().contains("\"code\":\"RATE_LIMITED\""));

    MockHttpServletResponse degradeResp = new MockHttpServletResponse();
    handler.handle(req, degradeResp, "/api/admin/v1/finance/allocations", new DegradeException("slow"));
    assertEquals(503, degradeResp.getStatus());
    assertTrue(degradeResp.getContentAsString().contains("\"code\":\"SERVICE_DEGRADED\""));

    MockHttpServletResponse authResp = new MockHttpServletResponse();
    handler.handle(req, authResp, "/api/admin/v1/finance/allocations", new AuthorityException("denied"));
    assertEquals(403, authResp.getStatus());
    assertTrue(authResp.getContentAsString().contains("\"code\":\"SENTINEL_AUTHORITY_DENIED\""));

    assertEquals(1.0, registry.counter(
        "alop.sentinel.blocked", "service", "alop-finance", "kind", "flow",
        "resource", "/api/admin/v1/finance/allocations").count());
    assertEquals(1.0, registry.counter(
        "alop.sentinel.blocked", "service", "alop-finance", "kind", "degrade",
        "resource", "/api/admin/v1/finance/allocations").count());
  }

  @Test
  void loadsBaselineRulesAndIgnoresMalformedJsonSafely() {
    AlopSentinelProperties props = new AlopSentinelProperties();
    props.setEnabled(true);
    AlopSentinelProperties.FlowRuleSpec f = new AlopSentinelProperties.FlowRuleSpec();
    f.setResource("GET:/api/admin/v1/assets");
    f.setQps(150);
    props.setFlowRules(List.of(f));

    AlopSentinelProperties.DegradeRuleSpec d = new AlopSentinelProperties.DegradeRuleSpec();
    d.setResource("rpc:finance:reserveQuota");
    d.setGrade(1);
    d.setCount(0.5);
    d.setTimeWindowSeconds(15);
    props.setDegradeRules(List.of(d));

    AlopSentinelRuleLoader.loadBaselineRules(props);
    assertEquals(1, FlowRuleManager.getRules().size());
    assertEquals(150.0, FlowRuleManager.getRules().get(0).getCount());
    assertEquals(1, DegradeRuleManager.getRules().size());
    assertEquals(15, DegradeRuleManager.getRules().get(0).getTimeWindow());

    assertTrue(AlopSentinelRuleLoader.parseFlowRulesJson("{bad json").isEmpty());
    assertEquals(1, AlopSentinelRuleLoader.parseFlowRulesJson(
        "[{\"resource\":\"/api/admin/v1/bills\",\"grade\":1,\"count\":80}]").size());
  }
}
