package cc.ivera.alop.framework.sentinel;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads local YAML baseline Sentinel flow/degrade rules and parses Nacos dynamic JSON rule payloads.
 * Malformed JSON is rejected safely without clearing active protection rules.
 */
public final class AlopSentinelRuleLoader {

  private static final Logger log = LoggerFactory.getLogger(AlopSentinelRuleLoader.class);
  private static final ObjectMapper MAPPER = new ObjectMapper()
      .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

  private AlopSentinelRuleLoader() {
  }

  public static void loadBaselineRules(AlopSentinelProperties properties) {
    if (properties == null) {
      return;
    }
    List<FlowRule> flowRules = new ArrayList<>();
    for (AlopSentinelProperties.FlowRuleSpec spec : properties.getFlowRules()) {
      if (spec == null || spec.getResource() == null || spec.getResource().isBlank() || spec.getQps() <= 0) {
        continue;
      }
      FlowRule rule = new FlowRule(spec.getResource().trim());
      rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
      rule.setCount(spec.getQps());
      rule.setControlBehavior(RuleConstant.CONTROL_BEHAVIOR_DEFAULT);
      flowRules.add(rule);
    }
    if (!flowRules.isEmpty()) {
      List<FlowRule> merged = new ArrayList<>(FlowRuleManager.getRules());
      merged.removeIf(existing -> flowRules.stream().anyMatch(r -> r.getResource().equals(existing.getResource())));
      merged.addAll(flowRules);
      FlowRuleManager.loadRules(merged);
      log.info("Loaded {} baseline Sentinel flow rules", flowRules.size());
    }

    List<DegradeRule> degradeRules = new ArrayList<>();
    for (AlopSentinelProperties.DegradeRuleSpec spec : properties.getDegradeRules()) {
      if (spec == null || spec.getResource() == null || spec.getResource().isBlank()) {
        continue;
      }
      DegradeRule rule = new DegradeRule(spec.getResource().trim());
      rule.setGrade(spec.getGrade());
      rule.setCount(spec.getCount());
      rule.setTimeWindow(Math.max(1, spec.getTimeWindowSeconds()));
      rule.setMinRequestAmount(Math.max(1, spec.getMinRequestAmount()));
      rule.setStatIntervalMs(Math.max(1000, spec.getStatIntervalMs()));
      rule.setSlowRatioThreshold(spec.getSlowRatioThreshold());
      degradeRules.add(rule);
    }
    if (!degradeRules.isEmpty()) {
      List<DegradeRule> merged = new ArrayList<>(DegradeRuleManager.getRules());
      merged.removeIf(existing -> degradeRules.stream().anyMatch(r -> r.getResource().equals(existing.getResource())));
      merged.addAll(degradeRules);
      DegradeRuleManager.loadRules(merged);
      log.info("Loaded {} baseline Sentinel degrade rules", degradeRules.size());
    }
  }

  public static List<FlowRule> parseFlowRulesJson(String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<FlowRule> rules = MAPPER.readValue(json, new TypeReference<List<FlowRule>>() {});
      return rules == null ? List.of() : List.copyOf(rules);
    } catch (Exception ex) {
      log.warn("Ignoring malformed Sentinel flow rules JSON: {}", ex.getMessage());
      return List.of();
    }
  }

  public static List<DegradeRule> parseDegradeRulesJson(String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<DegradeRule> rules = MAPPER.readValue(json, new TypeReference<List<DegradeRule>>() {});
      return rules == null ? List.of() : List.copyOf(rules);
    } catch (Exception ex) {
      log.warn("Ignoring malformed Sentinel degrade rules JSON: {}", ex.getMessage());
      return List.of();
    }
  }
}
