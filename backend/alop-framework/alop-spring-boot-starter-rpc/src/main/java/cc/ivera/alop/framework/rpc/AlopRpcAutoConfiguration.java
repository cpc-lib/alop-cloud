package cc.ivera.alop.framework.rpc;

import com.alibaba.csp.sentinel.adapter.dubbo3.config.DubboAdapterGlobalConfig;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;

/**
 * Wires ALOP Dubbo 3 security context (reusing {@code alop.internal.auth-token} and
 * {@code alop.security.internal.enabled} when RPC-specific overrides are unset) and registers
 * fail-closed Sentinel Dubbo 3 fallback handlers globally.
 */
@AutoConfiguration
@EnableConfigurationProperties(AlopRpcProperties.class)
public class AlopRpcAutoConfiguration {

  private final AlopRpcProperties properties;
  private final Environment environment;
  private final ObjectProvider<MeterRegistry> meterRegistryProvider;

  public AlopRpcAutoConfiguration(
      AlopRpcProperties properties,
      Environment environment,
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    this.properties = properties;
    this.environment = environment;
    this.meterRegistryProvider = meterRegistryProvider;
  }

  @PostConstruct
  void initializeRpcSecurityAndSentinel() {
    String appName = environment.getProperty("spring.application.name", "alop-service");
    boolean effectiveSecEnabled = properties.getSecurity().getEnabled() != null
        ? properties.getSecurity().getEnabled()
        : Boolean.parseBoolean(environment.getProperty("alop.security.internal.enabled", "false"));
    String effectiveToken = properties.getSecurity().getToken();
    if (effectiveToken == null || effectiveToken.isBlank()) {
      effectiveToken = environment.getProperty("alop.internal.auth-token", "");
    }
    if (properties.isEnabled()) {
      properties.getSecurity().validateIfEnabled(effectiveSecEnabled, effectiveToken);
    }

    AlopRpcSecurityContext.configure(
        appName,
        effectiveSecEnabled,
        effectiveToken,
        properties.getSecurity().getTenantHeaderExemptMethods(),
        meterRegistryProvider.getIfAvailable());

    DubboAdapterGlobalConfig.setConsumerFallback(new AlopDubboSentinelFallback("consumer"));
    DubboAdapterGlobalConfig.setProviderFallback(new AlopDubboSentinelFallback("provider"));
  }
}
