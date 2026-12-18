package com.company.alop.tenant.infrastructure.config;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import java.util.Map;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.ssl.DefaultSslBundleRegistry;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.ssl.SslManagerBundle;
import org.springframework.boot.ssl.SslOptions;
import org.springframework.boot.ssl.SslStoreBundle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class IamPlatformAuthorizationClientConfigurationTest {
    @Test
    void missingUrlOrSslBundleFailsContextStartup() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(SslBundles.class, DefaultSslBundleRegistry::new);
            context.register(IamPlatformAuthorizationClientConfiguration.class);
            assertThrows(BeanCreationException.class, context::refresh);
        }
    }

    @Test
    void validHttpsPropertiesAndRegisteredSslBundleWirePort() throws Exception {
        SSLContext sslContext = SSLContext.getDefault();
        SslBundle bundle = new SslBundle() {
            @Override
            public SslStoreBundle getStores() {
                return SslStoreBundle.NONE;
            }

            @Override
            public org.springframework.boot.ssl.SslBundleKey getKey() {
                return org.springframework.boot.ssl.SslBundleKey.NONE;
            }

            @Override
            public SslOptions getOptions() {
                return SslOptions.NONE;
            }

            @Override
            public String getProtocol() {
                return "TLS";
            }

            @Override
            public SslManagerBundle getManagers() {
                return SslManagerBundle.from(SslStoreBundle.NONE, org.springframework.boot.ssl.SslBundleKey.NONE);
            }

            @Override
            public SSLContext createSslContext() {
                return sslContext;
            }
        };
        DefaultSslBundleRegistry registry = new DefaultSslBundleRegistry();
        registry.registerBundle("iam-client", bundle);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "alop.security.iam.platform.base-url", "https://iam.internal:8443",
                    "alop.security.iam.platform.ssl-bundle", "iam-client",
                    "alop.security.iam.platform.timeout", "500ms")));
            context.registerBean(SslBundles.class, () -> registry);
            context.register(IamPlatformAuthorizationClientConfiguration.class);
            context.refresh();

            assertNotNull(context.getBean(PlatformAuthorizationPort.class));
        }
    }
}
