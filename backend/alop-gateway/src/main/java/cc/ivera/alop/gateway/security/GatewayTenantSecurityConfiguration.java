package cc.ivera.alop.gateway.security;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.ssl.SslOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Fail-fast Gateway security wiring for local RS256 JWT verification,
 * mTLS live membership verification against IAM, and parallel mTLS live Tenant ACTIVE
 * admission verification against alop-tenant.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
        GatewayJwtProperties.class,
        IamMembershipClientProperties.class,
        TenantAdmissionClientProperties.class
})
public class GatewayTenantSecurityConfiguration {
    private static final int MAX_JWKS_BYTES = 256 * 1024;
    private static final int MAX_VERIFY_RESPONSE_BYTES = 16 * 1024;

    @Bean
    @ConditionalOnMissingBean(ReactiveJwtDecoder.class)
    ReactiveJwtDecoder gatewayJwtDecoder(GatewayJwtProperties properties) {
        properties.validate();
        HttpClient jwkHttpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getJwkTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpConnector connector = new JdkClientHttpConnector(jwkHttpClient);
        connector.setReadTimeout(properties.getJwkTimeout());
        WebClient jwkWebClient = WebClient.builder()
                .clientConnector(connector)
                .codecs(c -> c.defaultCodecs().maxInMemorySize(MAX_JWKS_BYTES))
                .build();

        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withJwkSetUri(properties.getJwkSetUri().trim())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .webClient(jwkWebClient)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(claimSetConverter());
        return decoder;
    }

    @Bean("iamMembershipWebClient")
    @Qualifier("iamMembershipWebClient")
    WebClient iamMembershipWebClient(
            IamMembershipClientProperties properties,
            SslBundles sslBundles,
            ObjectProvider<ObservationRegistry> observationRegistryProvider) {
        properties.validate();
        return buildMtlsWebClient(
                properties.getBaseUrl(), properties.getSslBundle(), properties.getVerifyTimeout(),
                sslBundles, observationRegistryProvider != null ? observationRegistryProvider.getIfAvailable() : null);
    }

    WebClient iamMembershipWebClient(IamMembershipClientProperties properties, SslBundles sslBundles) {
        return iamMembershipWebClient(properties, sslBundles, null);
    }

    @Bean("tenantAdmissionWebClient")
    @Qualifier("tenantAdmissionWebClient")
    WebClient tenantAdmissionWebClient(
            TenantAdmissionClientProperties properties,
            SslBundles sslBundles,
            ObjectProvider<ObservationRegistry> observationRegistryProvider) {
        properties.validate();
        return buildMtlsWebClient(
                properties.getBaseUrl(), properties.getSslBundle(), properties.getVerifyTimeout(),
                sslBundles, observationRegistryProvider != null ? observationRegistryProvider.getIfAvailable() : null);
    }

    WebClient tenantAdmissionWebClient(TenantAdmissionClientProperties properties, SslBundles sslBundles) {
        return tenantAdmissionWebClient(properties, sslBundles, null);
    }

    @Bean
    GatewayMembershipAuthority gatewayMembershipAuthority(
            @Qualifier("iamMembershipWebClient") WebClient iamMembershipWebClient,
            IamMembershipClientProperties properties,
            @Value("${alop.internal.auth-token:}") String internalAuthToken) {
        properties.validate();
        return new IamMembershipAuthorityClient(
                iamMembershipWebClient, properties.getVerifyTimeout(), properties.getMaxInFlight(),
                internalAuthToken);
    }

    @Bean
    GatewayTenantAdmissionAuthority gatewayTenantAdmissionAuthority(
            @Qualifier("tenantAdmissionWebClient") WebClient tenantAdmissionWebClient,
            TenantAdmissionClientProperties properties,
            @Value("${alop.internal.auth-token:}") String internalAuthToken) {
        properties.validate();
        return new TenantAdmissionClient(
                tenantAdmissionWebClient, properties.getVerifyTimeout(), properties.getMaxInFlight(),
                internalAuthToken);
    }

    @Bean("publicRoutePolicy")
    @Qualifier("publicRoutePolicy")
    GatewayAuthRoutePolicy gatewayAuthRoutePolicy(IamMembershipClientProperties properties) {
        return new GatewayAuthRoutePolicy(properties.getPublicPaths());
    }

    @Bean("tenantBypassRoutePolicy")
    @Qualifier("tenantBypassRoutePolicy")
    GatewayAuthRoutePolicy tenantBypassRoutePolicy(TenantAdmissionClientProperties properties) {
        return new GatewayAuthRoutePolicy(properties.getBypassPaths());
    }

    @Bean
    GatewayJwtTenantFilter gatewayJwtTenantFilter(ReactiveJwtDecoder gatewayJwtDecoder,
            GatewayMembershipAuthority gatewayMembershipAuthority,
            GatewayTenantAdmissionAuthority gatewayTenantAdmissionAuthority,
            GatewayJwtProperties jwtProperties,
            @Qualifier("publicRoutePolicy") GatewayAuthRoutePolicy routePolicy,
            @Qualifier("tenantBypassRoutePolicy") GatewayAuthRoutePolicy tenantBypassPolicy,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        jwtProperties.validate();
        return new GatewayJwtTenantFilter(
                gatewayJwtDecoder,
                gatewayMembershipAuthority,
                gatewayTenantAdmissionAuthority,
                jwtProperties.getIssuer().trim(),
                jwtProperties.getAudience().trim(),
                Clock.systemUTC(),
                routePolicy,
                tenantBypassPolicy,
                meterRegistryProvider.getIfAvailable());
    }

    private static WebClient buildMtlsWebClient(URI baseUrl, String sslBundleName,
            Duration timeout, SslBundles sslBundles, ObservationRegistry observationRegistry) {
        if (sslBundles == null) {
            throw new IllegalStateException("SslBundles is required for internal mTLS verification");
        }
        SslBundle bundle = sslBundles.getBundle(sslBundleName.trim());
        SSLContext sslContext = bundle.createSslContext();
        if (sslContext == null) {
            throw new IllegalStateException("SSLContext is required for mTLS bundle " + sslBundleName);
        }
        SSLParameters sslParameters = sslContext.getDefaultSSLParameters();
        sslParameters.setEndpointIdentificationAlgorithm("HTTPS");
        SslOptions options = bundle.getOptions();
        if (options != null && options.isSpecified()) {
            if (options.getCiphers() != null) {
                sslParameters.setCipherSuites(options.getCiphers());
            }
            if (options.getEnabledProtocols() != null) {
                sslParameters.setProtocols(options.getEnabledProtocols());
            }
        }
        HttpClient httpClient = HttpClient.newBuilder()
                .sslContext(sslContext)
                .sslParameters(sslParameters)
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpConnector connector = new JdkClientHttpConnector(httpClient);
        connector.setReadTimeout(timeout);
        WebClient.Builder builder = WebClient.builder()
                .baseUrl(baseUrl.toString())
                .clientConnector(connector)
                .codecs(c -> c.defaultCodecs().maxInMemorySize(MAX_VERIFY_RESPONSE_BYTES));
        if (observationRegistry != null) {
            builder.observationRegistry(observationRegistry);
        }
        return builder.build();
    }

    /**
     * Prevents Spring Security's default MappedJwtClaimSetConverter from synthesizing
     * a future {@code iat = exp - 1s} when a valid RFC 7519 JWT omits {@code iat}.
     */
    public static Converter<Map<String, Object>, Map<String, Object>> claimSetConverter() {
        MappedJwtClaimSetConverter delegate = MappedJwtClaimSetConverter.withDefaults(Map.of());
        return rawClaims -> {
            boolean hadIat = rawClaims != null && rawClaims.get("iat") != null;
            Map<String, Object> converted = new LinkedHashMap<>(delegate.convert(rawClaims));
            if (!hadIat) {
                converted.remove("iat");
            }
            return converted;
        };
    }
}
