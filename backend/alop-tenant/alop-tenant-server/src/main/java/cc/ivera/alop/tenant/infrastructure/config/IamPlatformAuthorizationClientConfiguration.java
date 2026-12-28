package cc.ivera.alop.tenant.infrastructure.config;

import cc.ivera.alop.tenant.application.security.PlatformAuthorizationPort;
import cc.ivera.alop.tenant.infrastructure.security.IamPlatformAuthorizationClient;
import cc.ivera.alop.tenant.infrastructure.security.IamPlatformAuthorizationClientProperties;
import java.net.http.HttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IamPlatformAuthorizationClientProperties.class)
public class IamPlatformAuthorizationClientConfiguration {
    @Bean
    PlatformAuthorizationPort platformAuthorizationPort(
            IamPlatformAuthorizationClientProperties properties, SslBundles sslBundles,
            @Value("${alop.internal.auth-token:}") String internalAuthToken) {
        properties.validate();
        SslBundle bundle = sslBundles.getBundle(properties.getSslBundle());
        HttpClient httpClient = HttpClient.newBuilder()
                .sslContext(bundle.createSslContext())
                .connectTimeout(properties.getTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.getTimeout());
        RestClient restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl().toString())
                .requestFactory(requestFactory)
                .build();
        return new IamPlatformAuthorizationClient(restClient, internalAuthToken);
    }
}
