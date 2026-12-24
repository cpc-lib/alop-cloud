package com.company.alop.tax.infrastructure.integration;

import com.company.alop.tax.api.enums.TaxMode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Objects;

/**
 * Micrometer metrics adapter implementing SPEC section 14 without high-cardinality {@code tenantId} labels:
 * <ul>
 *   <li>{@code tax_rule_published_total{scope}}</li>
 *   <li>{@code tax_calculate_total{mode}}</li>
 *   <li>{@code tax_calculate_latency_seconds}</li>
 *   <li>{@code tax_rule_overlap_conflict_total}</li>
 *   <li>{@code tax_rule_not_effective_total}</li>
 * </ul>
 */
public class TaxMetricsRecorder {

  private final MeterRegistry registry;
  private final Timer calculateLatency;
  private final Counter overlapConflicts;
  private final Counter notEffective;

  public TaxMetricsRecorder(MeterRegistry registry) {
    this.registry = Objects.requireNonNull(registry, "registry must not be null");
    this.calculateLatency = Timer.builder("tax_calculate_latency_seconds")
        .description("Latency of deterministic tax calculation")
        .register(registry);
    this.overlapConflicts = Counter.builder("tax_rule_overlap_conflict_total")
        .description("Count of tax rule effective interval overlap conflicts")
        .register(registry);
    this.notEffective = Counter.builder("tax_rule_not_effective_total")
        .description("Count of calculations with no effective tax rule")
        .register(registry);
  }

  public void recordRulePublished(boolean platformScope) {
    registry.counter("tax_rule_published_total", "scope", platformScope ? "platform" : "tenant")
        .increment();
  }

  public void recordCalculation(TaxMode mode, Duration duration) {
    Objects.requireNonNull(mode, "mode must not be null");
    registry.counter("tax_calculate_total", "mode", mode.name()).increment();
    if (duration != null && !duration.isNegative()) {
      calculateLatency.record(duration);
    }
  }

  public void recordOverlapConflict() {
    overlapConflicts.increment();
  }

  public void recordNotEffective() {
    notEffective.increment();
  }
}
