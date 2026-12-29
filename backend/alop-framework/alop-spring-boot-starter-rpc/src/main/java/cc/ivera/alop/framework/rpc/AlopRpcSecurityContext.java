package cc.ivera.alop.framework.rpc;

import cc.ivera.alop.framework.security.InternalTokenVerifier;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Set;

/**
 * Shared runtime configuration holder read by Dubbo SPI-loaded filters
 * ({@link AlopDubboConsumerAuthFilter} and {@link AlopDubboProviderAuthFilter}).
 */
public final class AlopRpcSecurityContext {

  private static volatile String serviceName = "alop-service";
  private static volatile boolean securityEnabled = false;
  private static volatile String internalToken = "";
  private static volatile InternalTokenVerifier tokenVerifier = new InternalTokenVerifier("");
  private static volatile Set<String> tenantExemptMethods = Set.of();
  private static volatile MeterRegistry meterRegistry;

  private AlopRpcSecurityContext() {
  }

  public static void configure(
      String appName,
      boolean enforceSecurity,
      String token,
      Set<String> exemptMethods,
      MeterRegistry registry) {
    serviceName = (appName == null || appName.isBlank()) ? "alop-service" : appName.trim();
    securityEnabled = enforceSecurity;
    internalToken = token == null ? "" : token.trim();
    tokenVerifier = new InternalTokenVerifier(internalToken);
    tenantExemptMethods = exemptMethods == null ? Set.of() : Set.copyOf(exemptMethods);
    meterRegistry = registry;
  }

  public static void reset() {
    configure("alop-service", false, "", Set.of(), null);
  }

  public static String serviceName() {
    return serviceName;
  }

  public static boolean isSecurityEnabled() {
    return securityEnabled;
  }

  public static String internalToken() {
    return internalToken;
  }

  public static InternalTokenVerifier tokenVerifier() {
    return tokenVerifier;
  }

  public static boolean isTenantExempt(String interfaceName, String methodName) {
    if (tenantExemptMethods.isEmpty()) {
      return false;
    }
    return tenantExemptMethods.contains(interfaceName + "#" + methodName)
        || tenantExemptMethods.contains(methodName);
  }

  public static MeterRegistry meterRegistry() {
    return meterRegistry;
  }
}
