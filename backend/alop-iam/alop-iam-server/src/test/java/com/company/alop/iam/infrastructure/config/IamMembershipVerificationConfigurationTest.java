package com.company.alop.iam.infrastructure.config;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.iam.application.service.MembershipVerificationService;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.interfaces.internal.MembershipVerificationController;
import com.company.alop.iam.interfaces.internal.PlatformAuthorizationController;
import com.sun.net.httpserver.HttpServer;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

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

    @Test
    void jwkRestTemplateRejectsOversizedJwksBodyAndDoesNotFollowRedirects() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/huge", exchange -> {
            byte[] payload = new byte[300 * 1024];
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.createContext("/huge-chunked", exchange -> {
            byte[] payload = new byte[300 * 1024];
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            byte[] payload = "{\"keys\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            RestTemplate restTemplate = IamJwtConfiguration.jwkRestTemplate(Duration.ofSeconds(2));
            RestClientException sizedErr = assertThrows(RestClientException.class,
                    () -> restTemplate.getForObject("http://127.0.0.1:" + port + "/huge", String.class));
            assertTrue(causeChainContains(sizedErr, "exceeds maximum size"), "got: " + sizedErr);
            RestClientException chunkedErr = assertThrows(RestClientException.class,
                    () -> restTemplate.getForObject("http://127.0.0.1:" + port + "/huge-chunked", String.class));
            assertTrue(causeChainContains(chunkedErr, "exceeds maximum size"), "got: " + chunkedErr);
            var redirectResponse = restTemplate.getForEntity("http://127.0.0.1:" + port + "/redirect", String.class);
            assertEquals(302, redirectResponse.getStatusCode().value());
        } finally {
            server.stop(0);
        }
    }

    private static boolean causeChainContains(Throwable error, String text) {
        for (Throwable cursor = error; cursor != null; cursor = cursor.getCause()) {
            if (cursor.getMessage() != null && cursor.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }
}
