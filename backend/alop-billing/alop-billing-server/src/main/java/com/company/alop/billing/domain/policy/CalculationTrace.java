package com.company.alop.billing.domain.policy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable calculation trace preserving every step and snapshot attribute for auditability.
 */
public final class CalculationTrace {
  public record Step(
      ChargeCalculationOrder stage,
      BigDecimal inputAmount,
      BigDecimal outputAmount,
      String detail) {}

  private final String policyName;
  private final Map<String, String> attributes;
  private final List<Step> steps;

  private CalculationTrace(String policyName, Map<String, String> attributes, List<Step> steps) {
    this.policyName = policyName;
    this.attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    this.steps = List.copyOf(steps);
  }

  public static Builder builder(String policyName) {
    return new Builder(policyName);
  }

  public String policyName() { return policyName; }
  public Map<String, String> attributes() { return attributes; }
  public List<Step> steps() { return steps; }

  public String toJson() {
    StringBuilder sb = new StringBuilder();
    sb.append("{\"policy\":\"").append(escape(policyName)).append("\"");
    if (!attributes.isEmpty()) {
      sb.append(",\"attributes\":{");
      boolean first = true;
      for (Map.Entry<String, String> entry : attributes.entrySet()) {
        if (!first) sb.append(',');
        first = false;
        sb.append('"').append(escape(entry.getKey())).append("\":\"")
            .append(escape(entry.getValue())).append('"');
      }
      sb.append('}');
    }
    sb.append(",\"steps\":[");
    for (int i = 0; i < steps.size(); i++) {
      Step s = steps.get(i);
      if (i > 0) sb.append(',');
      sb.append("{\"stage\":\"").append(s.stage().name())
          .append("\",\"in\":\"").append(s.inputAmount().toPlainString())
          .append("\",\"out\":\"").append(s.outputAmount().toPlainString())
          .append("\",\"detail\":\"").append(escape(s.detail())).append("\"}");
    }
    sb.append("]}");
    return sb.toString();
  }

  private static String escape(String value) {
    if (value == null) return "";
    return value.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r");
  }

  public static final class Builder {
    private final String policyName;
    private final Map<String, String> attributes = new LinkedHashMap<>();
    private final List<Step> steps = new ArrayList<>();

    private Builder(String policyName) {
      this.policyName = (policyName == null || policyName.isBlank()) ? "UNKNOWN" : policyName.trim();
    }

    public Builder attribute(String key, Object value) {
      if (key != null && !key.isBlank() && value != null) {
        attributes.put(key.trim(), String.valueOf(value));
      }
      return this;
    }

    public Builder step(
        ChargeCalculationOrder stage, BigDecimal input, BigDecimal output, String detail) {
      steps.add(new Step(stage, input, output, detail == null ? "" : detail));
      return this;
    }

    public CalculationTrace build() {
      return new CalculationTrace(policyName, attributes, steps);
    }
  }
}
