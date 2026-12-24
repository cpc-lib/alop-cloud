package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** Guards gateway reactive connection pool, compression, and concurrency settings. */
class GatewayRuntimePoolPolicyTest {

  @Test
  void gatewayApplicationYamlEnablesReactivePoolAndCompression() throws Exception {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    List<PropertySource<?>> sources = loader.load("application", new ClassPathResource("application.yml"));
    StandardEnvironment env = new StandardEnvironment();
    for (PropertySource<?> ps : sources) {
      env.getPropertySources().addLast(ps);
    }

    assertEquals("elastic", env.getProperty("spring.cloud.gateway.server.webflux.httpclient.pool.type"));
    assertEquals("true", env.getProperty("spring.cloud.gateway.server.webflux.httpclient.compression"));
    assertEquals("true", env.getProperty("server.compression.enabled"));
    int maxConn = Integer.parseInt(
        env.getProperty("spring.cloud.gateway.server.webflux.httpclient.pool.max-connections", "0"));
    assertTrue(maxConn >= 1000, "Gateway HTTP client pool max-connections should be >= 1000, got " + maxConn);
    int iamInFlight = Integer.parseInt(env.getProperty("alop.security.iam.max-in-flight", "0"));
    int tenantInFlight = Integer.parseInt(env.getProperty("alop.security.tenant.max-in-flight", "0"));
    assertTrue(iamInFlight >= 256, "IAM verify max-in-flight should be >= 256, got " + iamInFlight);
    assertTrue(tenantInFlight >= 256, "Tenant verify max-in-flight should be >= 256, got " + tenantInFlight);
  }
}
