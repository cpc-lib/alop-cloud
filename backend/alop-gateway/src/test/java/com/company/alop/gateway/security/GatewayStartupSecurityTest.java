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
import org.springframework.web.reactive.function.client.WebClient;

class GatewayStartupSecurityTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "alop.security.jwt.jwk-set-uri",
            "alop.security.jwt.issuer",
            "alop.security.jwt.audience",
            "alop.security.iam.base-url",
            "alop.security.iam.ssl-bundle",
            "alop.security.tenant.base-url",
            "alop.security.tenant.ssl-bundle"
    })
    void missingRequiredSecurityPropertyFailsStartupWithSpecificCause(String missingKey) throws Exception {
        Map<String, Object> props = new HashMap<>(validProps());
        props.remove(missingKey);

        BeansException failure = assertStartupFailsWithBundle(props, validRegistry());
        assertTrue(rootCauseChainContains(failure, missingKey),
                "Expected failure cause to mention " + missingKey + ", got: " + failure);
    }

    @Test
    void rejectsPlaintextHttpForJwksIamAndTenantBaseUrlsAndUnregisteredSslBundlesAndWildcardPaths() throws Exception {
        Map<String, Object> httpIam = new HashMap<>(validProps());
        httpIam.put("alop.security.iam.base-url", "http://iam.internal:8080");
        BeansException iamFailure = assertStartupFailsWithBundle(httpIam, validRegistry());
        assertTrue(rootCauseChainContains(iamFailure, "alop.security.iam.base-url"));

        Map<String, Object> httpTenant = new HashMap<>(validProps());
        httpTenant.put("alop.security.tenant.base-url", "http://tenant.internal:8080");
        BeansException tenantFailure = assertStartupFailsWithBundle(httpTenant, validRegistry());
        assertTrue(rootCauseChainContains(tenantFailure, "alop.security.tenant.base-url"));

        Map<String, Object> httpJwks = new HashMap<>(validProps());
        httpJwks.put("alop.security.jwt.jwk-set-uri", "http://iam.internal:8080/.well-known/jwks.json");
        BeansException jwksFailure = assertStartupFailsWithBundle(httpJwks, validRegistry());
        assertTrue(rootCauseChainContains(jwksFailure, "alop.security.jwt.jwk-set-uri"));

        assertThrows(IllegalArgumentException.class, () -> new GatewayAuthRoutePolicy(List.of("/api/public/**")));
        assertThrows(IllegalArgumentException.class, () -> new GatewayAuthRoutePolicy(List.of("/api/../health")));
        assertThrows(IllegalArgumentException.class, () -> new GatewayAuthRoutePolicy(List.of("relative/path")));

        // Unregistered IAM SSL bundle fails startup fail-closed.
        BeansException iamBundleFailure = assertStartupFailsWithBundle(validProps(), new DefaultSslBundleRegistry());
        assertTrue(rootCauseChainContains(iamBundleFailure, "gateway-iam-client"));

        // Registered IAM bundle but missing Tenant SSL bundle fails startup fail-closed.
        DefaultSslBundleRegistry iamOnly = new DefaultSslBundleRegistry();
        iamOnly.registerBundle("gateway-iam-client", dummyBundle());
        BeansException tenantBundleFailure = assertStartupFailsWithBundle(validProps(), iamOnly);
        assertTrue(rootCauseChainContains(tenantBundleFailure, "gateway-tenant-client"));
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
    void wiresAllSecurityBeansWhenHttpsAndSslBundlesConfiguredEvenWithAnotherWebClientBean() throws Exception {
        DefaultSslBundleRegistry registry = validRegistry();

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", validProps()));
            context.registerBean(SslBundles.class, () -> registry);
            context.registerBean("otherWebClient", WebClient.class, () -> WebClient.builder().build());
            context.register(GatewayTenantSecurityConfiguration.class);
            context.refresh();

            assertNotNull(context.getBean(GatewayMembershipAuthority.class));
            assertNotNull(context.getBean(GatewayTenantAdmissionAuthority.class));
            assertNotNull(context.getBean(GatewayJwtTenantFilter.class));
            assertEquals(3, context.getBeansOfType(WebClient.class).size());
        }
    }

    private static DefaultSslBundleRegistry validRegistry() throws Exception {
        DefaultSslBundleRegistry registry = new DefaultSslBundleRegistry();
        registry.registerBundle("gateway-iam-client", dummyBundle());
        registry.registerBundle("gateway-tenant-client", dummyBundle());
        return registry;
    }

    private static SslBundle dummyBundle() throws Exception {
        SSLContext defaultCtx = SSLContext.getDefault();
        return new SslBundle() {
            @Override public SslStoreBundle getStores() { return SslStoreBundle.NONE; }
            @Override public SslBundleKey getKey() { return SslBundleKey.NONE; }
            @Override public SslOptions getOptions() { return SslOptions.NONE; }
            @Override public String getProtocol() { return "TLS"; }
            @Override public SslManagerBundle getManagers() {
                return SslManagerBundle.from(SslStoreBundle.NONE, SslBundleKey.NONE);
            }
            @Override public SSLContext createSslContext() { return defaultCtx; }
        };
    }

    private static BeansException assertStartupFailsWithBundle(Map<String, Object> props, SslBundles registry) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(SslBundles.class, () -> registry);
            context.register(GatewayTenantSecurityConfiguration.class);
            return assertThrows(BeansException.class, context::refresh);
        }
    }

    private static boolean rootCauseChainContains(Throwable failure, String expectedText) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor.getMessage() != null && cursor.getMessage().contains(expectedText)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static Map<String, Object> validProps() {
        return Map.ofEntries(
                Map.entry("alop.security.jwt.jwk-set-uri", "https://iam.internal:8443/.well-known/jwks.json"),
                Map.entry("alop.security.jwt.issuer", "https://iam.alop.internal"),
                Map.entry("alop.security.jwt.audience", "alop-api"),
                Map.entry("alop.security.iam.base-url", "https://iam.internal:8443"),
                Map.entry("alop.security.iam.ssl-bundle", "gateway-iam-client"),
                Map.entry("alop.security.iam.verify-timeout", "500ms"),
                Map.entry("alop.security.iam.max-in-flight", "128"),
                Map.entry("alop.security.tenant.base-url", "https://tenant.internal:8443"),
                Map.entry("alop.security.tenant.ssl-bundle", "gateway-tenant-client"),
                Map.entry("alop.security.tenant.verify-timeout", "500ms"),
                Map.entry("alop.security.tenant.max-in-flight", "128"));
    }
}
