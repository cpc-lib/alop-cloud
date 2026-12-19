package com.company.alop.notification;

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

/** Regression test ensuring alop-notification public-paths are exact-match and include only HMAC callbacks. */
class NotificationApplicationYamlPolicyTest {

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
            "/callbacks/notification/sms/aliyun",
            "/callbacks/notification/email/aliyun"),
        publicPaths);
    assertFalse(publicPaths.contains("/api/admin/v1/notifications"));
    assertFalse(publicPaths.contains("/api/app/v1/notifications"));
    assertTrue(env.containsProperty("alop.notification.callback.secret"));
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
