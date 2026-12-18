package com.company.alop.iam.infrastructure.config;

import com.company.alop.iam.application.service.JwtPlatformAuthorizer;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcPlatformAuthorizationAuthority;
import java.time.Clock;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.JwtDecoder;

@Configuration(proxyBeanMethods = false)
@Import(IamJwtConfiguration.class)
public class IamPlatformAuthorizationConfiguration {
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

    public static Converter<Map<String, Object>, Map<String, Object>> claimSetConverter() {
        return IamJwtConfiguration.claimSetConverter();
    }
}
