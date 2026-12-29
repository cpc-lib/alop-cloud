package cc.ivera.alop.framework.sentinel;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Governance properties for ALOP Sentinel integration.
 *
 * <p>Supports local YAML baseline rules (fail-safe defaults when Nacos Config is unreachable)
 * alongside Nacos dynamic rule sync (non-secret rules only; secrets are never stored in Nacos).
 */
@ConfigurationProperties(prefix = "alop.sentinel")
public class AlopSentinelProperties {

  private boolean enabled = false;
  private List<FlowRuleSpec> flowRules = new ArrayList<>();
  private List<DegradeRuleSpec> degradeRules = new ArrayList<>();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public List<FlowRuleSpec> getFlowRules() {
    return flowRules;
  }

  public void setFlowRules(List<FlowRuleSpec> flowRules) {
    this.flowRules = flowRules == null ? new ArrayList<>() : new ArrayList<>(flowRules);
  }

  public List<DegradeRuleSpec> getDegradeRules() {
    return degradeRules;
  }

  public void setDegradeRules(List<DegradeRuleSpec> degradeRules) {
    this.degradeRules = degradeRules == null ? new ArrayList<>() : new ArrayList<>(degradeRules);
  }

  public static class FlowRuleSpec {
    private String resource;
    private double qps = 200.0;

    public String getResource() {
      return resource;
    }

    public void setResource(String resource) {
      this.resource = resource;
    }

    public double getQps() {
      return qps;
    }

    public void setQps(double qps) {
      this.qps = qps;
    }
  }

  public static class DegradeRuleSpec {
    private String resource;
    /** SLOW_REQUEST_RATIO (0), ERROR_RATIO (1), ERROR_COUNT (2). */
    private int grade = 1;
    private double count = 0.5;
    private int timeWindowSeconds = 10;
    private int minRequestAmount = 10;
    private int statIntervalMs = 10_000;
    private double slowRatioThreshold = 0.5;

    public String getResource() {
      return resource;
    }

    public void setResource(String resource) {
      this.resource = resource;
    }

    public int getGrade() {
      return grade;
    }

    public void setGrade(int grade) {
      this.grade = grade;
    }

    public double getCount() {
      return count;
    }

    public void setCount(double count) {
      this.count = count;
    }

    public int getTimeWindowSeconds() {
      return timeWindowSeconds;
    }

    public void setTimeWindowSeconds(int timeWindowSeconds) {
      this.timeWindowSeconds = timeWindowSeconds;
    }

    public int getMinRequestAmount() {
      return minRequestAmount;
    }

    public void setMinRequestAmount(int minRequestAmount) {
      this.minRequestAmount = minRequestAmount;
    }

    public int getStatIntervalMs() {
      return statIntervalMs;
    }

    public void setStatIntervalMs(int statIntervalMs) {
      this.statIntervalMs = statIntervalMs;
    }

    public double getSlowRatioThreshold() {
      return slowRatioThreshold;
    }

    public void setSlowRatioThreshold(double slowRatioThreshold) {
      this.slowRatioThreshold = slowRatioThreshold;
    }
  }
}
