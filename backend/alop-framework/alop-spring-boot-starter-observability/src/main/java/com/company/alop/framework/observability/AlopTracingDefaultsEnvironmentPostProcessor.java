package com.company.alop.framework.observability;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Provides safe, lowest-precedence Micrometer Tracing (Brave) + Zipkin defaults across all
 * 22 ALOP Cloud services so W3C trace propagation is always active while Zipkin HTTP export
 * stays opt-in via {@code ALOP_ZIPKIN_ENABLED=true} (keeping offline tests silent).
 */
public class AlopTracingDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

  public static final String PROPERTY_SOURCE_NAME = "alopObservabilityTracingDefaults";

  @Override
  public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
    if (environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
      return;
    }
    Map<String, Object> defaults = new LinkedHashMap<>();
    defaults.put("management.tracing.enabled", "${ALOP_TRACING_ENABLED:true}");
    defaults.put("management.tracing.sampling.probability", "${ALOP_TRACING_SAMPLING_PROBABILITY:1.0}");
    defaults.put("management.zipkin.tracing.endpoint", "${ALOP_ZIPKIN_ENDPOINT:http://localhost:9411/api/v2/spans}");
    defaults.put("management.zipkin.tracing.export.enabled", "${ALOP_ZIPKIN_ENABLED:false}");
    defaults.put("spring.reactor.context-propagation", "auto");
    environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaults));
  }

  @Override
  public int getOrder() {
    return Ordered.LOWEST_PRECEDENCE;
  }
}
