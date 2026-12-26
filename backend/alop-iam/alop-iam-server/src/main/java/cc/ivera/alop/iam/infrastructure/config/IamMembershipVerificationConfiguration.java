package cc.ivera.alop.iam.infrastructure.config;

import cc.ivera.alop.iam.application.service.AuthSessionStore;
import cc.ivera.alop.iam.application.service.JwtMembershipAuthenticator;
import cc.ivera.alop.iam.application.service.MembershipVerificationService;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcMembershipAuthority;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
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
            IamJwtProperties properties,
            ObjectProvider<AuthSessionStore> sessionStoreProvider,
            @Value("${alop.security.auth.require-session-jti:true}") boolean requireSessionJti) {
        properties.validate();
        AuthSessionStore sessionStore = sessionStoreProvider.getIfAvailable();
        return new JwtMembershipAuthenticator(
                jwtDecoder,
                authority,
                properties.getIssuer().trim(),
                properties.getAudience().trim(),
                Clock.systemUTC(),
                sessionStore,
                sessionStore != null && requireSessionJti);
    }

    @Bean
    MembershipVerificationService membershipVerificationService(
            JwtMembershipAuthenticator authenticator) {
        return new MembershipVerificationService(authenticator);
    }
}
