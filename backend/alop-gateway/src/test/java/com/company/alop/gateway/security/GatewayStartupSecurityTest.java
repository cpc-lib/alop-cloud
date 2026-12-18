package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeansException;
import org.springframework.boot.ssl.DefaultSslBundleRegistry;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundleKey;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.ssl.SslManagerBundle;
import org.springframework.boot.ssl.SslOptions;
import org.springframework.boot.ssl.SslStoreBundle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class GatewayStartupSecurityTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "alop.security.jwt.jwk-set-uri",
            "alop.security.jwt.issuer",
            "alop.security.jwt.audience",
            "alop.security.iam.base-url",
            "alop.security.iam.ssl-bundle"
    })
    void missingRequiredSecurityPropertyFailsStartup(String missingKey) {
        Map<String, Object> props = new HashMap<>(validProps());
        props.remove(missingKey);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(SslBundles.class, DefaultSslBundleRegistry::new);
            context.register(GatewayTenantSecurityConfiguration.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }

    @Test
    void rejectsPlaintextHttpForJwksAndIamBaseUrlAndWildcardPublicPaths() {
        Map<String, Object> httpIam = new HashMap<>(validProps());
        httpIam.put("alop.security.iam.base-url", "http://iam.internal:8080");
        assertStartupFails(httpIam);

        Map<String, Object> httpJwks = new HashMap<>(validProps());
        httpJwks.put("alop.security.jwt.jwk-set-uri", "http://iam.internal:8080/.well-known/jwks.json");
        assertStartupFails(httpJwks);

        assertThrows(IllegalArgumentException.class, () -> new GatewayAuthRoutePolicy(List.of("/api/public/**")));
        assertThrows(IllegalArgumentException.class, () -> new GatewayAuthRoutePolicy(List.of("/api/../health")));
        assertThrows(IllegalArgumentException.class, () -> new GatewayAuthRoutePolicy(List.of("relative/path")));

        // Unregistered SSL bundle fails startup fail-closed.
        assertStartupFails(validProps());
    }

    @Test
    void claimSetConverterDoesNotSynthesizeIatWhenOmitted() {
        var converter = GatewayTenantSecurityConfiguration.claimSetConverter();
        Map<String, Object> converted = converter.convert(Map.of(
                "sub", "42",
                "exp", java.time.Instant.parse("2026-10-25T13:00:00Z").getEpochSecond()));
        assertNotNull(converted);
        assertFalse(converted.containsKey("iat"));
        assertNotNull(converted.get("exp"));
    }

    @Test
    void wiresAllSecurityBeansWhenHttpsAndSslBundleConfigured() throws Exception {
        DefaultSslBundleRegistry registry = new DefaultSslBundleRegistry();
        SSLContext defaultCtx = SSLContext.getDefault();
        registry.registerBundle("gateway-iam-client", new SslBundle() {
            @Override public SslStoreBundle getStores() { return SslStoreBundle.NONE; }
            @Override public SslBundleKey getKey() { return SslBundleKey.NONE; }
            @Override public SslOptions getOptions() { return SslOptions.NONE; }
            @Override public String getProtocol() { return "TLS"; }
            @Override public SslManagerBundle getManagers() {
                return SslManagerBundle.from(SslStoreBundle.NONE, SslBundleKey.NONE);
            }
            @Override public SSLContext createSslContext() { return defaultCtx; }
        });

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", validProps()));
            context.registerBean(SslBundles.class, () -> registry);
            context.register(GatewayTenantSecurityConfiguration.class);
            context.refresh();

            assertNotNull(context.getBean(GatewayMembershipAuthority.class));
            assertNotNull(context.getBean(GatewayAuthRoutePolicy.class));
            assertNotNull(context.getBean(GatewayJwtTenantFilter.class));
        }
    }

    private static void assertStartupFails(Map<String, Object> props) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(SslBundles.class, DefaultSslBundleRegistry::new);
            context.register(GatewayTenantSecurityConfiguration.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }

    private static Map<String, Object> validProps() {
        return Map.of(
                "alop.security.jwt.jwk-set-uri", "https://iam.internal:8443/.well-known/jwks.json",
                "alop.security.jwt.issuer", "https://iam.alop.internal",
                "alop.security.jwt.audience", "alop-api",
                "alop.security.iam.base-url", "https://iam.internal:8443",
                "alop.security.iam.ssl-bundle", "gateway-iam-client",
                "alop.security.iam.verify-timeout", "500ms",
                "alop.security.iam.max-in-flight", "128");
    }
}
