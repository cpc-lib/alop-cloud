package cc.ivera.alop.iam.infrastructure.config;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.iam.application.service.AesGcmPrivateKeyCipher;
import cc.ivera.alop.iam.application.service.AuthRefreshTokenStore;
import cc.ivera.alop.iam.application.service.AuthRepository;
import cc.ivera.alop.iam.application.service.AuthService;
import cc.ivera.alop.iam.application.service.AuthSessionStore;
import cc.ivera.alop.iam.application.service.CaptchaVerificationPort;
import cc.ivera.alop.iam.application.service.IamSigningKeyRepository;
import cc.ivera.alop.iam.application.service.IamSigningKeyService;
import cc.ivera.alop.iam.application.service.JwtTokenIssuer;
import cc.ivera.alop.iam.application.service.KeyEncryptionPort;
import cc.ivera.alop.iam.application.service.LoginAttemptGuard;
import cc.ivera.alop.iam.application.service.PasswordCredentialRepository;
import cc.ivera.alop.iam.application.service.PasswordCredentialService;
import cc.ivera.alop.iam.application.service.SupportSessionStore;
import cc.ivera.alop.iam.application.service.TenantDirectoryClient;
import cc.ivera.alop.iam.application.service.TenantRbacRepository;
import cc.ivera.alop.iam.application.service.TenantRbacService;
import cc.ivera.alop.iam.infrastructure.client.HttpTenantDirectoryClient;
import cc.ivera.alop.iam.infrastructure.client.HttpTenantSupportSessionStore;
import cc.ivera.alop.iam.infrastructure.integration.HttpCaptchaVerificationAdapter;
import cc.ivera.alop.iam.infrastructure.integration.HttpKmsEnvelopeKeyEncryptionAdapter;
import cc.ivera.alop.iam.infrastructure.integration.RedisAuthRefreshTokenStore;
import cc.ivera.alop.iam.infrastructure.integration.RedisAuthSessionStore;
import cc.ivera.alop.iam.infrastructure.integration.RedisLoginAttemptGuard;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcPasswordCredentialRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcTenantRbacRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import javax.net.ssl.SSLParameters;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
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
  @ConditionalOnMissingBean(SnowflakeIdGenerator.class)
  SnowflakeIdGenerator iamIdGenerator(@Value("${alop.iam.worker-id:23}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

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
      SnowflakeIdGenerator iamIdGenerator) {
    return new TenantRbacService(
        rbacRepository, authRepository, new BCryptPasswordEncoder(),
        iamIdGenerator::nextId, dataSource, iamAuditLogWriter);
  }

  @Bean
  IamSigningKeyRepository iamSigningKeyRepository(DataSource dataSource) {
    return new JdbcIamSigningKeyRepository(dataSource);
  }

  @Bean
  @ConditionalOnMissingBean(KeyEncryptionPort.class)
  @Conditional(AnyKeyEncryptionConfiguredCondition.class)
  KeyEncryptionPort keyEncryptionPort(
      @Value("${alop.security.auth.key-encryption-provider:local}") String provider,
      @Value("${alop.security.auth.key-encryption-key:}") String masterKey,
      @Value("${alop.security.auth.kms.base-url:}") String kmsBaseUrl,
      @Value("${alop.security.auth.kms.key-id:}") String kmsKeyId,
      @Value("${alop.security.auth.kms.api-token:}") String kmsApiToken,
      @Value("${alop.security.auth.kms.timeout:2s}") Duration kmsTimeout) {
    String mode = provider == null ? "local" : provider.trim();
    if ("kms".equalsIgnoreCase(mode)) {
      HttpKmsEnvelopeKeyEncryptionAdapter adapter =
          new HttpKmsEnvelopeKeyEncryptionAdapter(kmsBaseUrl, kmsKeyId, kmsApiToken, kmsTimeout);
      if (!adapter.isConfigured()) {
        throw new IllegalStateException(
            "alop.security.auth.key-encryption-provider=kms requires HTTPS base-url, key-id, and api-token");
      }
      return adapter;
    }
    if (mode.isEmpty() || "local".equalsIgnoreCase(mode)) {
      return new AesGcmPrivateKeyCipher(masterKey);
    }
    throw new IllegalArgumentException(
        "Unsupported alop.security.auth.key-encryption-provider: " + mode);
  }

  @Bean
  @ConditionalOnMissingBean(IamSigningKeyService.class)
  @Conditional(AnyKeyEncryptionConfiguredCondition.class)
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
  JdbcAuditLogWriter iamAuditLogWriter(SnowflakeIdGenerator iamIdGenerator) {
    return new JdbcAuditLogWriter(iamIdGenerator::nextId);
  }

  @Bean
  @ConditionalOnMissingBean(AuthSessionStore.class)
  @ConditionalOnClass(StringRedisTemplate.class)
  @Conditional(AnyKeyEncryptionConfiguredCondition.class)
  AuthSessionStore authSessionStore(StringRedisTemplate redisTemplate) {
    return new RedisAuthSessionStore(redisTemplate);
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "false", matchIfMissing = true)
  static class HttpTenantMtlsClientsConfiguration {

    @Bean
    @ConditionalOnMissingBean(TenantDirectoryClient.class)
    @ConditionalOnProperty(prefix = "alop.security.tenant", name = "base-url")
    TenantDirectoryClient tenantDirectoryClient(
        @Value("${alop.security.tenant.base-url}") String tenantBaseUrl,
        @Value("${alop.security.tenant.ssl-bundle:}") String sslBundleName,
        @Value("${alop.security.tenant.directory-timeout:500ms}") Duration timeout,
        @Value("${alop.internal.auth-token:}") String internalAuthToken,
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
      return new HttpTenantDirectoryClient(client, uri.toString(), timeout, internalAuthToken);
    }

    @Bean
    @ConditionalOnMissingBean(SupportSessionStore.class)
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
  }

  @Bean
  @ConditionalOnMissingBean(CaptchaVerificationPort.class)
  @ConditionalOnProperty(prefix = "alop.security.auth.captcha", name = "enabled", havingValue = "true")
  CaptchaVerificationPort captchaVerificationPort(
      @Value("${alop.security.auth.captcha.endpoint:}") String endpoint,
      @Value("${alop.security.auth.captcha.secret:}") String secret,
      @Value("${alop.security.auth.captcha.timeout:2s}") Duration timeout) {
    HttpCaptchaVerificationAdapter adapter = new HttpCaptchaVerificationAdapter(endpoint, secret, timeout);
    if (!adapter.isConfigured()) {
      throw new IllegalStateException(
          "alop.security.auth.captcha.enabled=true requires HTTPS endpoint and secret");
    }
    return adapter;
  }

  @Bean
  PasswordCredentialRepository passwordCredentialRepository(
      DataSource dataSource,
      JdbcAuditLogWriter iamAuditLogWriter,
      SnowflakeIdGenerator iamIdGenerator) {
    return new JdbcPasswordCredentialRepository(
        dataSource, iamIdGenerator::nextId, iamAuditLogWriter);
  }

  @Bean
  PasswordCredentialService passwordCredentialService(
      AuthRepository authRepository,
      PasswordCredentialRepository credentialRepository,
      ObjectProvider<LoginAttemptGuard> loginAttemptGuardProvider,
      ObjectProvider<StringRedisTemplate> redisTemplateProvider,
      @Value("${alop.security.auth.lockout.max-attempts:5}") int maxAttempts,
      @Value("${alop.security.auth.lockout.window:15m}") Duration failureWindow,
      @Value("${alop.security.auth.lockout.duration:15m}") Duration lockoutDuration,
      @Value("${alop.security.auth.password.history-depth:5}") int historyDepth,
      @Value("${alop.security.auth.password.max-age:90d}") Duration maxAge) {
    LoginAttemptGuard attemptGuard = loginAttemptGuardProvider.getIfAvailable();
    StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
    if (attemptGuard == null && redisTemplate != null) {
      attemptGuard = new RedisLoginAttemptGuard(redisTemplate, maxAttempts, failureWindow, lockoutDuration);
    }
    return new PasswordCredentialService(
        authRepository, credentialRepository, new BCryptPasswordEncoder(),
        attemptGuard, Clock.systemUTC(), historyDepth, maxAge);
  }

  @Bean
  @Conditional(AnyKeyEncryptionConfiguredCondition.class)
  AuthService authService(
      AuthRepository authRepository,
      TenantDirectoryClient tenantDirectoryClient,
      IamSigningKeyService signingKeyService,
      JwtDecoder jwtDecoder,
      AuthSessionStore sessionStore,
      ObjectProvider<AuthRefreshTokenStore> refreshTokenStoreProvider,
      ObjectProvider<LoginAttemptGuard> loginAttemptGuardProvider,
      ObjectProvider<PasswordCredentialService> credentialServiceProvider,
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
        refreshTokenTtl,
        credentialServiceProvider.getIfAvailable());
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

  /** Matches when either a local master key or KMS envelope encryption mode is configured. */
  static final class AnyKeyEncryptionConfiguredCondition extends AnyNestedCondition {
    AnyKeyEncryptionConfiguredCondition() {
      super(ConfigurationPhase.REGISTER_BEAN);
    }

    @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-key")
    static class LocalKeyConfigured {
    }

    @ConditionalOnProperty(prefix = "alop.security.auth", name = "key-encryption-provider", havingValue = "kms")
    static class KmsProviderConfigured {
    }
  }
}
