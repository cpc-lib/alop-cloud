package com.company.alop.iam;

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

/** Regression test ensuring alop-iam downstream public-paths stay exact-match (no wildcards). */
class IamApplicationYamlPolicyTest {

  @Test
  void bundledApplicationYamlHasExactMatchPublicPaths() throws Exception {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yml"));
    StandardEnvironment env = new StandardEnvironment();
    for (PropertySource<?> ps : sources) {
      env.getPropertySources().addLast(ps);
    }

    Binder binder = Binder.get(env);
    List<String> publicPaths = binder
        .bind("alop.security.downstream.public-paths", Bindable.listOf(String.class))
        .orElse(List.of());

    for (String path : publicPaths) {
      DownstreamJwtSecurityProperties.validateExactPath(path);
    }
    assertTrue(publicPaths.contains("/api/admin/v1/auth/login"));
    assertTrue(publicPaths.contains("/api/admin/v1/auth/refresh"));
    assertTrue(publicPaths.contains("/api/admin/v1/auth/password/change"));
    assertTrue(publicPaths.contains("/api/admin/v1/auth/me/profile"));
    assertTrue(publicPaths.contains("/api/app/v1/auth/login"));
    assertTrue(publicPaths.contains("/api/platform/v1/support-sessions"));
    assertTrue(publicPaths.contains("/api/platform/v1/signing-keys/rotate"));
    assertTrue(publicPaths.contains("/api/platform/v1/signing-keys/retire"));
    assertFalse(publicPaths.contains("/api/app/v1/me"));
    assertFalse(publicPaths.contains("/api/app/v1/me/profile"));
    assertFalse(publicPaths.contains("/api/admin/v1/users"));
  }
}
