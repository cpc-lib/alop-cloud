package com.company.alop.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.security.DownstreamJwtSecurityProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** Regression test ensuring alop-payment public-paths are exact-match and include only HMAC callbacks. */
class PaymentApplicationYamlPolicyTest {

  @Test
  void bundledApplicationYamlHasExactMatchWebhookPublicPathsAndSecretBinding() throws Exception {
    StandardEnvironment env = loadYaml();
    Binder binder = Binder.get(env);
    List<String> publicPaths = binder
        .bind("alop.security.downstream.public-paths", Bindable.listOf(String.class))
        .orElse(List.of());

    for (String path : publicPaths) {
      DownstreamJwtSecurityProperties.validateExactPath(path);
    }
    assertEquals(
        List.of(
            "/api/callback/v1/payments/wechat",
            "/api/callback/v1/payments/alipay",
            "/api/callback/v1/refunds/wechat",
            "/api/callback/v1/refunds/alipay"),
        publicPaths);
    assertFalse(publicPaths.contains("/api/admin/v1/payments"));
    assertFalse(publicPaths.contains("/api/app/v1/payments"));
    assertTrue(env.containsProperty("alop.payment.callback.secret"));
  }

  private static StandardEnvironment loadYaml() throws Exception {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yml"));
    StandardEnvironment env = new StandardEnvironment();
    for (PropertySource<?> ps : sources) {
      env.getPropertySources().addLast(ps);
    }
    return env;
  }
}
