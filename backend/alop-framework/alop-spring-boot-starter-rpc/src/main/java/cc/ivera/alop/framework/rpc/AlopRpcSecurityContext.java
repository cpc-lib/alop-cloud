package cc.ivera.alop.framework.rpc;

import cc.ivera.alop.framework.security.InternalTokenVerifier;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Set;

/**
 * Shared runtime configuration holder read by Dubbo SPI-loaded filters
 * ({@link AlopDubboConsumerAuthFilter} and {@link AlopDubboProviderAuthFilter}).
 */
public final class AlopRpcSecurityContext {

  private record Snapshot(
      String serviceName,
      boolean securityEnabled,
      String internalToken,
      InternalTokenVerifier tokenVerifier,
      Set<String> tenantExemptMethods,
      MeterRegistry meterRegistry) {
  }

  private static final Snapshot DEFAULT =
      new Snapshot("alop-service", false, "", new InternalTokenVerifier(""), Set.of(), null);

  private static volatile Snapshot current = DEFAULT;

  private AlopRpcSecurityContext() {
  }

  public static void configure(
      String appName,
      boolean enforceSecurity,
      String token,
      Set<String> exemptMethods,
      MeterRegistry registry) {
    String cleanApp = (appName == null || appName.isBlank()) ? "alop-service" : appName.trim();
    String cleanToken = token == null ? "" : token.trim();
    Set<String> cleanExempt = exemptMethods == null ? Set.of() : Set.copyOf(exemptMethods);
    current = new Snapshot(
        cleanApp, enforceSecurity, cleanToken, new InternalTokenVerifier(cleanToken), cleanExempt, registry);
  }

  public static void reset() {
    current = DEFAULT;
  }

  public static String serviceName() {
    return current.serviceName();
  }

  public static boolean isSecurityEnabled() {
    return current.securityEnabled();
  }

  public static String internalToken() {
    return current.internalToken();
  }

  public static InternalTokenVerifier tokenVerifier() {
    return current.tokenVerifier();
  }

  public static boolean isTenantExempt(String interfaceName, String methodName) {
    Set<String> exempt = current.tenantExemptMethods();
    if (exempt.isEmpty()) {
      return false;
    }
    return exempt.contains(interfaceName + "#" + methodName)
        || exempt.contains(methodName);
  }

  public static MeterRegistry meterRegistry() {
    return current.meterRegistry();
  }
}
