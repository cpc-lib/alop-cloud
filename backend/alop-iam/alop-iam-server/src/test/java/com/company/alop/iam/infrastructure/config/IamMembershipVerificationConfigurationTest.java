package com.company.alop.iam.infrastructure.config;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.iam.application.service.MembershipVerificationService;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.interfaces.internal.MembershipVerificationController;
import com.company.alop.iam.interfaces.internal.PlatformAuthorizationController;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class IamMembershipVerificationConfigurationTest {
    @Test
    void missingSecurityPropertiesFailStartup() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.register(IamMembershipVerificationConfiguration.class);
            assertThrows(BeansException.class, context::refresh);
        }
    }

    @Test
    void coexistsWithPlatformAuthorizationConfigurationSharingSingleJwtDecoderBean() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "alop.security.jwt.jwk-set-uri", "https://iam.internal:8443/.well-known/jwks.json",
                    "alop.security.jwt.issuer", "https://iam.alop.internal",
                    "alop.security.jwt.audience", "alop-api")));
            context.registerBean(DataSource.class,
                    (java.util.function.Supplier<DataSource>) DriverManagerDataSource::new);
            context.register(
                    IamPlatformAuthorizationConfiguration.class,
                    IamMembershipVerificationConfiguration.class,
                    PlatformAuthorizationController.class,
                    MembershipVerificationController.class);
            context.refresh();

            assertEquals(1, context.getBeansOfType(JwtDecoder.class).size());
            assertNotNull(context.getBean(MembershipVerificationService.class));
            assertNotNull(context.getBean(PlatformAuthorizationService.class));
            assertNotNull(context.getBean(MembershipVerificationController.class));
            assertNotNull(context.getBean(PlatformAuthorizationController.class));
        }
    }

    @Test
    void applicationYmlConfiguresServerSslBundleAndClientAuthNeed() throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertNotNull(stream);
            String yaml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(yaml.contains("client-auth: need"));
            assertTrue(yaml.contains("bundle: ${ALOP_IAM_SERVER_SSL_BUNDLE:iam-server}"));
        }
    }
}
