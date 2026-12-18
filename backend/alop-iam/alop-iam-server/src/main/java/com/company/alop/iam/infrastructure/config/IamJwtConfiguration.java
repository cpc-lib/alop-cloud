package com.company.alop.iam.infrastructure.config;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

/** Shared fail-fast RS256 HTTPS JWKS decoder configuration for IAM internal verification endpoints. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IamJwtProperties.class)
public class IamJwtConfiguration {
    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder iamJwtDecoder(IamJwtProperties properties) {
        properties.validate();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.getJwkSetUri().trim())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .restOperations(jwkRestTemplate(properties.getJwkTimeout()))
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(claimSetConverter());
        return decoder;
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

    private static RestTemplate jwkRestTemplate(Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return new RestTemplate(factory);
    }
}
