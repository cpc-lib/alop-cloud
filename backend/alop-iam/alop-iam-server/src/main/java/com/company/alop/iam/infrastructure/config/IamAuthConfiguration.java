package com.company.alop.iam.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.iam.application.service.AesGcmPrivateKeyCipher;
import com.company.alop.iam.application.service.AuthRefreshTokenStore;
import com.company.alop.iam.application.service.AuthRepository;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.AuthSessionStore;
import com.company.alop.iam.application.service.IamSigningKeyRepository;
import com.company.alop.iam.application.service.IamSigningKeyService;
import com.company.alop.iam.application.service.JwtTokenIssuer;
import com.company.alop.iam.application.service.KeyEncryptionPort;
import com.company.alop.iam.application.service.LoginAttemptGuard;
import com.company.alop.iam.application.service.SupportSessionStore;
import com.company.alop.iam.application.service.TenantDirectoryClient;
import com.company.alop.iam.application.service.TenantRbacRepository;
import com.company.alop.iam.application.service.TenantRbacService;
import com.company.alop.iam.infrastructure.client.HttpTenantDirectoryClient;
import com.company.alop.iam.infrastructure.client.HttpTenantSupportSessionStore;
import com.company.alop.iam.infrastructure.integration.RedisAuthRefreshTokenStore;
import com.company.alop.iam.infrastructure.integration.RedisAuthSessionStore;
import com.company.alop.iam.infrastructure.integration.RedisLoginAttemptGuard;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcTenantRbacRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import javax.net.ssl.SSLParameters;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Spring Boot wiring for IAM DB-encrypted signing keys, Redis sessions, mTLS Tenant directory client,
 * Auth V1, and Tenant RBAC.
 */
@Configuration(proxyBeanMethods = false)
public class IamAuthConfiguration {

  private static final Duration MIN_TIMEOUT = Duration.ofMillis(1);
  private static final Duration MAX_TIMEOUT = Duration.ofSeconds(5);

  @Bean
  AuthRepository authRepository(DataSource dataSource) {
    return new JdbcAuthRepository(dataSource);
  }

  @Bean
  TenantRbacRepository tenantRbacRepository(DataSource dataSource) {
    return new JdbcTenantRbacRepository(dataSource);
  }

  @Bean
  TenantRbacService tenantRbacService(
      TenantRbacRepository rbacRepository,
      AuthRepository authRepository,
      DataSource dataSource,
      JdbcAuditLogWriter iamAuditLogWriter,
      @Value("${alop.iam.worker-id:23}") long workerId) {
    return new TenantRbacService(
        rbacRepository, authRepository, new BCryptPasswordEncoder(),
        new SnowflakeIdGenerator(workerId)::nextId, dataSource, iamAuditLogWriter);
  }

  @Bean
  IamSigningKeyRepository iamSigningKeyRepository(DataSource dataSource) {
    return new JdbcIamSigningKeyRepository(dataSource);
  }

  @Bean
  @ConditionalOnMissingBean(KeyEncryptionPort.class)
  @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-key")
  KeyEncryptionPort keyEncryptionPort(
      @Value("${alop.security.auth.key-encryption-key}") String masterKey) {
    return new AesGcmPrivateKeyCipher(masterKey);
  }

  @Bean
  @ConditionalOnMissingBean(IamSigningKeyService.class)
  @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-key")
  IamSigningKeyService iamSigningKeyService(
      IamSigningKeyRepository repository, KeyEncryptionPort keyEncryptionPort) {
    return new IamSigningKeyService(repository, keyEncryptionPort);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.auth", name = "bootstrap-signing-key-if-empty", havingValue = "true")
  ApplicationRunner iamSigningKeyBootstrapRunner(IamSigningKeyService signingKeyService) {
    return args -> signingKeyService.ensureActiveSigningKey("local-rs256-k1");
  }

  @Bean
  JdbcAuditLogWriter iamAuditLogWriter(@Value("${alop.iam.worker-id:23}") long workerId) {
    return new JdbcAuditLogWriter(new SnowflakeIdGenerator(workerId)::nextId);
  }

  @Bean
  @ConditionalOnMissingBean(AuthSessionStore.class)
  @ConditionalOnClass(StringRedisTemplate.class)
  @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-key")
  AuthSessionStore authSessionStore(StringRedisTemplate redisTemplate) {
    return new RedisAuthSessionStore(redisTemplate);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.tenant", name = "base-url")
  TenantDirectoryClient tenantDirectoryClient(
      @Value("${alop.security.tenant.base-url}") String tenantBaseUrl,
      @Value("${alop.security.tenant.ssl-bundle:}") String sslBundleName,
      @Value("${alop.security.tenant.directory-timeout:500ms}") Duration timeout,
      SslBundles sslBundles) {
    URI uri = validateHttpsBaseUrl(tenantBaseUrl);
    if (sslBundleName == null || sslBundleName.isBlank()) {
      throw new IllegalArgumentException("alop.security.tenant.ssl-bundle is required for mTLS");
    }
    if (timeout == null || timeout.compareTo(MIN_TIMEOUT) < 0 || timeout.compareTo(MAX_TIMEOUT) > 0) {
      throw new IllegalArgumentException("alop.security.tenant.directory-timeout must be between 1ms and 5s");
    }
    SslBundle bundle = sslBundles.getBundle(sslBundleName.trim());
    SSLParameters sslParams = new SSLParameters();
    sslParams.setEndpointIdentificationAlgorithm("HTTPS");
    HttpClient client = HttpClient.newBuilder()
        .sslContext(bundle.createSslContext())
        .sslParameters(sslParams)
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(timeout)
        .build();
    return new HttpTenantDirectoryClient(client, uri.toString(), timeout);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.tenant", name = "base-url")
  SupportSessionStore supportSessionStore(
      @Value("${alop.security.tenant.base-url}") String tenantBaseUrl,
      @Value("${alop.security.tenant.ssl-bundle:}") String sslBundleName,
      @Value("${alop.security.tenant.directory-timeout:500ms}") Duration timeout,
      @Value("${alop.internal.auth-token:}") String internalAuthToken,
      SslBundles sslBundles) {
    URI uri = validateHttpsBaseUrl(tenantBaseUrl);
    if (sslBundleName == null || sslBundleName.isBlank()) {
      throw new IllegalArgumentException("alop.security.tenant.ssl-bundle is required for mTLS");
    }
    SslBundle bundle = sslBundles.getBundle(sslBundleName.trim());
    SSLParameters sslParams = new SSLParameters();
    sslParams.setEndpointIdentificationAlgorithm("HTTPS");
    HttpClient client = HttpClient.newBuilder()
        .sslContext(bundle.createSslContext())
        .sslParameters(sslParams)
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(timeout)
        .build();
    return new HttpTenantSupportSessionStore(client, uri.toString(), internalAuthToken, timeout);
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-key")
  AuthService authService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      IamSigningKeyService signingKeyService,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      ObjectProvider<AuthRefreshTokenStore> refreshTokenStoreProvider,
      ObjectProvider<LoginAttemptGuard> loginAttemptGuardProvider,
      ObjectProvider<StringRedisTemplate> redisTemplateProvider,
      @Value("${alop.security.jwt.issuer}") String issuer,
      @Value("${alop.security.jwt.audience}") String audience,
      @Value("${alop.security.auth.access-token-ttl:30m}") Duration accessTokenTtl,
      @Value("${alop.security.auth.refresh-token-ttl:7d}") Duration refreshTokenTtl,
      @Value("${alop.security.auth.lockout.max-attempts:5}") int maxAttempts,
      @Value("${alop.security.auth.lockout.window:15m}") Duration failureWindow,
      @Value("${alop.security.auth.lockout.duration:15m}") Duration lockoutDuration) {
    JwtTokenIssuer tokenIssuer = new JwtTokenIssuer(signingKeyService, issuer, audience, Clock.systemUTC());
    StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
    AuthRefreshTokenStore refreshStore = refreshTokenStoreProvider.getIfAvailable();
    if (refreshStore == null && redisTemplate != null) {
      refreshStore = new RedisAuthRefreshTokenStore(redisTemplate);
    }
    LoginAttemptGuard attemptGuard = loginAttemptGuardProvider.getIfAvailable();
    if (attemptGuard == null && redisTemplate != null) {
      attemptGuard = new RedisLoginAttemptGuard(redisTemplate, maxAttempts, failureWindow, lockoutDuration);
    }
    return new AuthService(
        authRepository, tenantDirectoryClient, tokenIssuer, jwtDecoder, sessionStore,
        new BCryptPasswordEncoder(), issuer, audience, accessTokenTtl, Clock.systemUTC(),
        refreshStore,
        attemptGuard,
        refreshTokenTtl);
  }

  static URI validateHttpsBaseUrl(String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      throw new IllegalArgumentException("alop.security.tenant.base-url must be an https URI");
    }
    URI uri = URI.create(rawUrl.trim());
    if (!"https".equalsIgnoreCase(uri.getScheme())
        || uri.getHost() == null || uri.getHost().isBlank()
        || uri.getUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath()))) {
      throw new IllegalArgumentException(
          "alop.security.tenant.base-url must be an https root URI with host and no userInfo/query/fragment");
    }
    return uri;
  }
}
