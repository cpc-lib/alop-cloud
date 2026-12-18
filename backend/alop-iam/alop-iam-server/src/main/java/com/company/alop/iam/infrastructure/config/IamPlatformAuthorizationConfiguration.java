package com.company.alop.iam.infrastructure.config;

import com.company.alop.iam.application.service.JwtPlatformAuthorizer;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcPlatformAuthorizationAuthority;
import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IamJwtProperties.class)
public class IamPlatformAuthorizationConfiguration {
    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder iamJwtDecoder(IamJwtProperties properties) {
        properties.validate();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.getJwkSetUri().trim())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        return decoder;
    }

    @Bean
    JdbcPlatformAuthorizationAuthority jdbcPlatformAuthorizationAuthority(DataSource dataSource) {
        return new JdbcPlatformAuthorizationAuthority(dataSource);
    }

    @Bean
    PlatformAuthorizationService platformAuthorizationService(
            JwtDecoder jwtDecoder,
            JdbcPlatformAuthorizationAuthority authority,
            IamJwtProperties properties) {
        properties.validate();
        return new JwtPlatformAuthorizer(
                jwtDecoder,
                authority,
                properties.getIssuer().trim(),
                properties.getAudience().trim(),
                Clock.systemUTC());
    }
}
