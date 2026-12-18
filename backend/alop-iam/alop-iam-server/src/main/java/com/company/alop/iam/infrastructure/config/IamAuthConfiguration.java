package com.company.alop.iam.infrastructure.config;

import com.company.alop.iam.application.service.AesGcmPrivateKeyCipher;
import com.company.alop.iam.application.service.AuthRepository;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.AuthSessionStore;
import com.company.alop.iam.application.service.IamSigningKeyRepository;
import com.company.alop.iam.application.service.IamSigningKeyService;
import com.company.alop.iam.application.service.JwtTokenIssuer;
import com.company.alop.iam.application.service.TenantDirectoryClient;
import com.company.alop.iam.application.service.TenantRbacRepository;
import com.company.alop.iam.application.service.TenantRbacService;
import com.company.alop.iam.infrastructure.client.HttpTenantDirectoryClient;
import com.company.alop.iam.infrastructure.integration.RedisAuthSessionStore;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcTenantRbacRepository;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Spring Boot wiring for IAM DB-encrypted signing keys, Redis sessions, Auth V1, and Tenant RBAC.
 */
@Configuration(proxyBeanMethods = false)
public class IamAuthConfiguration {

  @Bean
  AuthRepository authRepository(DataSource dataSource) {
    return new JdbcAuthRepository(dataSource);
  }

  @Bean
  TenantRbacRepository tenantRbacRepository(DataSource dataSource) {
    return new JdbcTenantRbacRepository(dataSource);
  }

  @Bean
  TenantRbacService tenantRbacService(TenantRbacRepository rbacRepository, AuthRepository authRepository) {
    return new TenantRbacService(rbacRepository, authRepository);
  }

  @Bean
  IamSigningKeyRepository iamSigningKeyRepository(DataSource dataSource) {
    return new JdbcIamSigningKeyRepository(dataSource);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-key")
  AesGcmPrivateKeyCipher aesGcmPrivateKeyCipher(
      @Value("${alop.security.auth.key-encryption-key}") String masterKey) {
    return new AesGcmPrivateKeyCipher(masterKey);
  }

  @Bean
  @ConditionalOnBean(AesGcmPrivateKeyCipher.class)
  IamSigningKeyService iamSigningKeyService(
      IamSigningKeyRepository repository, AesGcmPrivateKeyCipher cipher) {
    return new IamSigningKeyService(repository, cipher);
  }

  @Bean
  @ConditionalOnBean(StringRedisTemplate.class)
  AuthSessionStore authSessionStore(StringRedisTemplate redisTemplate) {
    return new RedisAuthSessionStore(redisTemplate);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.tenant", name = "base-url")
  TenantDirectoryClient tenantDirectoryClient(
      @Value("${alop.security.tenant.base-url}") String tenantBaseUrl,
      @Value("${alop.security.tenant.directory-timeout:500ms}") Duration timeout) {
    HttpClient client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(timeout)
        .build();
    return new HttpTenantDirectoryClient(client, tenantBaseUrl, timeout);
  }

  @Bean
  @ConditionalOnBean({IamSigningKeyService.class, TenantDirectoryClient.class, AuthSessionStore.class, JwtDecoder.class})
  AuthService authService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      IamSigningKeyService signingKeyService,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      @Value("${alop.security.jwt.issuer}") String issuer,
      @Value("${alop.security.jwt.audience}") String audience,
      @Value("${alop.security.auth.access-token-ttl:30m}") Duration accessTokenTtl) {
    JwtTokenIssuer tokenIssuer = new JwtTokenIssuer(signingKeyService, issuer, audience, Clock.systemUTC());
    return new AuthService(
        authRepository, tenantDirectoryClient, tokenIssuer, jwtDecoder, sessionStore,
        issuer, audience, accessTokenTtl, Clock.systemUTC());
  }
}
