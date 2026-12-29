package cc.ivera.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;

/** Verifies the opt-in servlet wiring of {@link InternalZoneGuardFilter}. */
class AlopInternalZoneSecurityAutoConfigurationTest {

  private static final String TOKEN = "0123456789abcdef0123456789abcdef";

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(AlopInternalZoneSecurityAutoConfiguration.class));

  @Test
  void disabledByDefaultRegistersNoServletFilter() {
    runner.run(context -> {
      assertNull(context.getStartupFailure());
      assertNotNull(context.getBean(InternalZoneGuardFilter.class));
      assertTrue(context.getBeansOfType(FilterRegistrationBean.class).isEmpty());
    });
  }

  @Test
  void enabledWithSharedTokenRegistersFilterForInternalZone() {
    runner.withPropertyValues(
            "alop.security.internal.enabled=true",
            "alop.internal.auth-token=" + TOKEN)
        .run(context -> {
          assertNull(context.getStartupFailure());
          assertEquals(TOKEN, context.getBean(InternalZoneSecurityProperties.class).getToken());
          FilterRegistrationBean<?> registration = context.getBean(FilterRegistrationBean.class);
          assertTrue(registration.getUrlPatterns().contains("/*"));
          assertEquals(Ordered.HIGHEST_PRECEDENCE + 10, registration.getOrder());
        });
  }

  @Test
  void enabledWithoutAnyCredentialFailsFast() {
    runner.withPropertyValues("alop.security.internal.enabled=true")
        .run(context -> assertNotNull(context.getStartupFailure()));
  }

  @Test
  void enabledWithPlaceholderTokenFailsFast() {
    runner.withPropertyValues(
            "alop.security.internal.enabled=true",
            "alop.security.internal.token=CHANGE_ME")
        .run(context -> assertNotNull(context.getStartupFailure()));
  }

  @Test
  void exemptionListsBindFromKebabCaseProperties() {
    runner.withPropertyValues(
            "alop.security.internal.enabled=true",
            "alop.internal.auth-token=" + TOKEN,
            "alop.security.internal.tenant-header-exempt-paths[0]=/internal/iam/v1/platform/authorize",
            "alop.security.internal.tenant-header-exempt-path-prefixes[0]=/internal/tenant/v1/support-sessions/")
        .run(context -> {
          assertNull(context.getStartupFailure());
          InternalZoneSecurityProperties props =
              context.getBean(InternalZoneSecurityProperties.class);
          assertTrue(props.getTenantHeaderExemptPaths()
              .contains("/internal/iam/v1/platform/authorize"));
          assertTrue(props.getTenantHeaderExemptPathPrefixes()
              .contains("/internal/tenant/v1/support-sessions/"));
        });
  }

  @Test
  void requireMtlsWithoutAllowlistFailsFast() {
    runner.withPropertyValues(
            "alop.security.internal.enabled=true",
            "alop.security.internal.require-mtls=true")
        .run(context -> assertNotNull(context.getStartupFailure()));
  }
}
