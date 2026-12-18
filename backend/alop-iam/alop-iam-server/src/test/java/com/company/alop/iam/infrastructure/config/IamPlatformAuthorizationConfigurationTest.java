package com.company.alop.iam.infrastructure.config;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcPlatformAuthorizationAuthority;
import com.company.alop.iam.interfaces.internal.PlatformAuthorizationController;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeansException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class IamPlatformAuthorizationConfigurationTest {
    @ParameterizedTest
    @ValueSource(strings = {"alop.security.jwt.jwk-set-uri", "alop.security.jwt.issuer", "alop.security.jwt.audience"})
    void missingRequiredJwtPropertyPreventsStartup(String missingKey) {
        Map<String, Object> props = new HashMap<>(validProps());
        props.remove(missingKey);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.register(IamPlatformAuthorizationConfiguration.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://iam.internal:8080/.well-known/jwks.json",
            "file:///etc/jwks.json",
            "https:///missing-host",
            "https://user:pass@iam.internal/.well-known/jwks.json",
            "https://iam.internal/.well-known/jwks.json#frag",
            "not a uri",
            " ",
            "${ALOP_JWT_JWK_SET_URI}"
    })
    void rejectsPlaintextOrInvalidJwkSetUriAtStartup(String invalidUri) {
        Map<String, Object> props = new HashMap<>(validProps());
        props.put("alop.security.jwt.jwk-set-uri", invalidUri);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.register(IamPlatformAuthorizationConfiguration.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0ms", "50ms", "11s"})
    void rejectsUnboundedOrOutOfRangeJwkTimeoutAtStartup(String invalidTimeout) {
        Map<String, Object> props = new HashMap<>(validProps());
        props.put("alop.security.jwt.jwk-timeout", invalidTimeout);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.register(IamPlatformAuthorizationConfiguration.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }

    @Test
    void wiresDecoderAuthorityServiceAndControllerWhenConfigured() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", validProps()));
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.register(IamPlatformAuthorizationConfiguration.class, PlatformAuthorizationController.class);
            context.refresh();

            assertNotNull(context.getBean(JwtDecoder.class));
            assertNotNull(context.getBean(JdbcPlatformAuthorizationAuthority.class));
            assertNotNull(context.getBean(PlatformAuthorizationService.class));
            assertNotNull(context.getBean(PlatformAuthorizationController.class));
        }
    }

    @Test
    void reusesExistingJwtDecoderBeanWhenPresent() {
        JwtDecoder existing = token -> { throw new UnsupportedOperationException("custom"); };
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            Map<String, Object> props = new HashMap<>(validProps());
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.registerBean(JwtDecoder.class, () -> existing);
            context.register(IamPlatformAuthorizationConfiguration.class);
            context.refresh();

            assertSame(existing, context.getBean(JwtDecoder.class));
            assertNotNull(context.getBean(PlatformAuthorizationService.class));
        }
    }

    @Test
    void applicationYmlRequiresMtlsClientAuthAndJwtPropertiesWithoutHardcodedSecrets() throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertNotNull(stream);
            String yaml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(yaml.contains("client-auth: need"));
            assertTrue(yaml.contains("jwk-set-uri: ${ALOP_JWT_JWK_SET_URI}"));
            assertTrue(yaml.contains("issuer: ${ALOP_JWT_ISSUER}"));
            assertTrue(yaml.contains("audience: ${ALOP_JWT_AUDIENCE}"));
        }
    }

    private static Map<String, Object> validProps() {
        return Map.of(
                "alop.security.jwt.jwk-set-uri", "https://iam.internal:8443/.well-known/jwks.json",
                "alop.security.jwt.issuer", "https://issuer.example.test/iam",
                "alop.security.jwt.audience", "alop-admin");
    }
}
