package com.company.alop.framework.observability;

import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.exporter.FinishedSpan;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Zipkin span hygiene auto-configuration shared by all ALOP Cloud microservices.
 *
 * <p>Drops noisy {@code /actuator/**} probe spans before Zipkin export without suppressing
 * Prometheus metrics or business API spans.
 */
@AutoConfiguration
@ConditionalOnClass({SpanExportingPredicate.class, Tracer.class})
@ConditionalOnProperty(prefix = "alop.observability.zipkin", name = "filter-actuator-spans", havingValue = "true", matchIfMissing = true)
public class AlopZipkinTracingAutoConfiguration {

  private static final List<String> URI_TAG_KEYS = List.of(
      "uri", "http.route", "http.url", "http.target", "url.path");

  @Bean(name = "alopProbeSpanExportingPredicate")
  @ConditionalOnMissingBean(name = "alopProbeSpanExportingPredicate")
  SpanExportingPredicate alopProbeSpanExportingPredicate() {
    return AlopZipkinTracingAutoConfiguration::isNotActuatorProbeSpan;
  }

  static boolean isNotActuatorProbeSpan(FinishedSpan span) {
    if (span == null) {
      return false;
    }
    String name = span.getName();
    if (name != null && name.contains("/actuator")) {
      return false;
    }
    Map<String, String> tags = span.getTags();
    if (tags != null) {
      for (String key : URI_TAG_KEYS) {
        String val = tags.get(key);
        if (val != null && (val.startsWith("/actuator") || val.contains("/actuator/"))) {
          return false;
        }
      }
    }
    return true;
  }
}
