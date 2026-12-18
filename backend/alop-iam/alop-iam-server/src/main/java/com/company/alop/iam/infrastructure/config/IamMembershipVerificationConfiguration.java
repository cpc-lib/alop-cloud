package com.company.alop.iam.infrastructure.config;

import com.company.alop.iam.application.service.JwtMembershipAuthenticator;
import com.company.alop.iam.application.service.MembershipVerificationService;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcMembershipAuthority;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;

@Configuration(proxyBeanMethods = false)
@Import(IamJwtConfiguration.class)
public class IamMembershipVerificationConfiguration {
    @Bean
    JdbcMembershipAuthority jdbcMembershipAuthority(DataSource dataSource) {
        return new JdbcMembershipAuthority(dataSource);
    }

    @Bean
    JwtMembershipAuthenticator jwtMembershipAuthenticator(
            JwtDecoder jwtDecoder,
            JdbcMembershipAuthority authority,
            IamJwtProperties properties) {
        properties.validate();
        return new JwtMembershipAuthenticator(
                jwtDecoder,
                authority,
                properties.getIssuer().trim(),
                properties.getAudience().trim(),
                Clock.systemUTC());
    }

    @Bean
    MembershipVerificationService membershipVerificationService(
            JwtMembershipAuthenticator authenticator) {
        return new MembershipVerificationService(authenticator);
    }
}
