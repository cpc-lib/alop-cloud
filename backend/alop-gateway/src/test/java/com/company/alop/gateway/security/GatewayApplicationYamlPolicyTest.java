package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** Regression test ensuring bundled application.yml route policies stay exact-match (no wildcards). */
class GatewayApplicationYamlPolicyTest {

  @Test
  void bundledApplicationYamlPassesExactMatchRoutePolicies() throws Exception {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yml"));
    StandardEnvironment env = new StandardEnvironment();
    for (PropertySource<?> ps : sources) {
      env.getPropertySources().addLast(ps);
    }

    Binder binder = Binder.get(env);
    List<String> publicPaths = binder
        .bind("alop.security.iam.public-paths", Bindable.listOf(String.class))
        .orElse(List.of());
    List<String> bypassPaths = binder
        .bind("alop.security.tenant.bypass-paths", Bindable.listOf(String.class))
        .orElse(List.of());

    GatewayAuthRoutePolicy publicPolicy = new GatewayAuthRoutePolicy(publicPaths);
    new GatewayAuthRoutePolicy(bypassPaths);

    assertTrue(publicPolicy.isPublic("/api/admin/v1/auth/login"));
    assertTrue(publicPolicy.isPublic("/api/app/v1/auth/login"));
    assertTrue(publicPolicy.isPublic("/.well-known/jwks.json"));
    assertFalse(publicPolicy.isPublic("/api/admin/v1/assets"));
  }
}
