package cc.ivera.alop.framework.sentinel;

import com.alibaba.csp.sentinel.adapter.spring.webmvc_v6x.callback.BlockExceptionHandler;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration wiring ALOP Sentinel MVC block handler and baseline governance rules.
 */
@AutoConfiguration
@EnableConfigurationProperties(AlopSentinelProperties.class)
public class AlopSentinelAutoConfiguration {

  private final AlopSentinelProperties properties;

  public AlopSentinelAutoConfiguration(AlopSentinelProperties properties) {
    this.properties = properties;
  }

  @PostConstruct
  void applyBaselineRules() {
    if (properties.isEnabled()) {
      AlopSentinelRuleLoader.loadBaselineRules(properties);
    }
  }

  @Bean
  @ConditionalOnClass(BlockExceptionHandler.class)
  @ConditionalOnMissingBean(BlockExceptionHandler.class)
  @ConditionalOnProperty(prefix = "spring.cloud.sentinel", name = "enabled", havingValue = "true", matchIfMissing = true)
  BlockExceptionHandler alopSentinelBlockExceptionHandler(
      @Value("${spring.application.name:alop-service}") String serviceName,
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    return new AlopSentinelBlockExceptionHandler(serviceName, meterRegistryProvider.getIfAvailable());
  }
}
