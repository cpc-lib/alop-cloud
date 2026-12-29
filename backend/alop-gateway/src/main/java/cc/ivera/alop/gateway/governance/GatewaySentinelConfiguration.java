package cc.ivera.alop.gateway.governance;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.BlockRequestHandler;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures Sentinel WebFlux gateway block response handling and baseline route-level QPS
 * rules (which can be dynamically overridden at runtime via Nacos {@code ALOP_SENTINEL_GROUP}).
 */
@Configuration(proxyBeanMethods = false)
public class GatewaySentinelConfiguration {

  private static final Logger log = LoggerFactory.getLogger(GatewaySentinelConfiguration.class);

  @Bean
  public BlockRequestHandler gatewaySentinelBlockRequestHandler(
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    return new GatewaySentinelBlockRequestHandler(meterRegistryProvider.getIfAvailable());
  }

  @Bean
  public SmartInitializingSingleton gatewaySentinelBootstrap(
      BlockRequestHandler blockRequestHandler,
      @Value("${spring.cloud.sentinel.enabled:false}") boolean sentinelEnabled,
      @Value("${alop.gateway.sentinel.baseline-rules-enabled:true}") boolean baselineRulesEnabled) {
    return () -> {
      GatewayCallbackManager.setBlockHandler(blockRequestHandler);
      if (sentinelEnabled && baselineRulesEnabled) {
        Set<GatewayFlowRule> existing = GatewayRuleManager.getRules();
        if (existing == null || existing.isEmpty()) {
          Set<GatewayFlowRule> baseline = defaultBaselineRules();
          GatewayRuleManager.loadRules(baseline);
          log.info("Loaded {} baseline Sentinel GatewayFlowRule definitions", baseline.size());
        }
      }
    };
  }

  public static Set<GatewayFlowRule> defaultBaselineRules() {
    Set<GatewayFlowRule> rules = new LinkedHashSet<>();
    rules.add(routeRule("alop-iam-auth-public", 60, 20));
    rules.add(routeRule("alop-payment", 120, 40));
    rules.add(routeRule("alop-finance", 120, 40));
    rules.add(routeRule("alop-invoice", 80, 20));
    rules.add(routeRule("alop-asset", 300, 60));
    return rules;
  }

  private static GatewayFlowRule routeRule(String routeId, double qps, int burst) {
    GatewayFlowRule rule = new GatewayFlowRule(routeId);
    rule.setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_ROUTE_ID);
    rule.setCount(qps);
    rule.setIntervalSec(1);
    rule.setBurst(burst);
    return rule;
  }
}
