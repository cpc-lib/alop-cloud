package com.company.alop.framework.test.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.application.service.AesGcmPrivateKeyCipher;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.AuthSessionUnavailableException;
import com.company.alop.iam.application.service.IamSigningKeyService;
import com.company.alop.iam.application.service.JwtMembershipAuthenticator;
import com.company.alop.iam.application.service.JwtTokenIssuer;
import com.company.alop.iam.infrastructure.client.HttpTenantDirectoryClient;
import com.company.alop.iam.infrastructure.integration.RedisAuthSessionStore;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import com.company.alop.iam.infrastructure.persistence.repository.JdbcMembershipAuthority;
import com.company.alop.iam.interfaces.rest.JwksController;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantDirectoryRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mysql.cj.jdbc.MysqlDataSource;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * End-to-end integration test over real MySQL 8.4 + real Redis 7:
 * DB-encrypted RSA signing keys -> /.well-known/jwks.json -> login -> /auth/me ->
 * live /membership/verify -> logout immediate revocation -> key rotation -> Redis fail-closed 503.
 */
class IntegrationIamAuthAndJwksIT {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void loginJwksMeMembershipVerifyLogoutAndKeyRotationOverRealMysqlAndRedis() throws Exception {
    String jdbcUrl = System.getProperty("alop.mysql.jdbcUrl");
    String password = System.getProperty("alop.mysql.password");
    String redisHost = System.getProperty("alop.redis.host");
    String redisPortStr = System.getProperty("alop.redis.port");
    Assumptions.assumeTrue(jdbcUrl != null && !jdbcUrl.isBlank() && redisHost != null && redisPortStr != null,
        "Requires Docker MySQL + Redis system properties");

    MysqlDataSource ds = new MysqlDataSource();
    ds.setURL(jdbcUrl);
    ds.setUser("root");
    ds.setPassword(password);

    String bcryptHash = new BCryptPasswordEncoder().encode("AlopLogin#2026");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("DELETE FROM iam_signing_key");
      st.execute("DELETE FROM user_role WHERE tenant_id = 9101");
      st.execute("DELETE FROM role_permission WHERE role_id = 9201");
      st.execute("DELETE FROM role WHERE id = 9201");
      st.execute("DELETE FROM permission WHERE id = 9301");
      st.execute("DELETE FROM tenant_user_membership WHERE id = 9401");
      st.execute("DELETE FROM platform_user WHERE id = 9501");
      st.execute("DELETE FROM tenant WHERE id = 9101");

      st.execute("INSERT INTO tenant (id, tenant_create_request_id, tenant_code, tenant_name, tenant_type, status) "
          + "VALUES (9101, 'req-auth-demo-9101', 'auth-demo', 'Auth Demo Corp', 'ENTERPRISE', 'ACTIVE')");
      st.execute("INSERT INTO platform_user (id, username, password_hash, status) "
          + "VALUES (9501, 'auth_alice', '" + bcryptHash + "', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership (id, tenant_id, user_id, display_name, status) "
          + "VALUES (9401, 9101, 9501, 'Alice Auth', 'ACTIVE')");
      st.execute("INSERT INTO role (id, tenant_id, role_code, role_name, status) "
          + "VALUES (9201, 9101, 'TENANT_ADMIN', 'Tenant Admin', 'ACTIVE')");
      st.execute("INSERT INTO permission (id, permission_code, permission_name, module_code) "
          + "VALUES (9301, 'asset:read', 'Read Assets', 'asset')");
      st.execute("INSERT INTO role_permission (role_id, permission_id) VALUES (9201, 9301)");
      st.execute("INSERT INTO user_role (tenant_id, membership_id, role_id) VALUES (9101, 9401, 9201)");
    }

    byte[] masterKey = new byte[32];
    new SecureRandom().nextBytes(masterKey);
    IamSigningKeyService keyService = new IamSigningKeyService(
        new JdbcIamSigningKeyRepository(ds),
        new AesGcmPrivateKeyCipher(Base64.getEncoder().encodeToString(masterKey)));
    keyService.generateAndStoreActiveKey("it-k1");

    // Loopback HTTP server exposing live /.well-known/jwks.json and /internal/tenant/v1/directory/batch-query
    JwksController jwksController = new JwksController(keyService);
    JdbcTenantDirectoryRepository tenantDirRepo = new JdbcTenantDirectoryRepository(ds);
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/.well-known/jwks.json", exchange -> {
      byte[] json = mapper.writeValueAsBytes(jwksController.jwks().getBody());
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, json.length);
      try (OutputStream os = exchange.getResponseBody()) {
        os.write(json);
      }
    });
    server.createContext("/internal/tenant/v1/directory/batch-query", exchange -> {
      try {
        TenantDirectoryBatchQueryRequest req = mapper.readValue(
            exchange.getRequestBody(), TenantDirectoryBatchQueryRequest.class);
        byte[] json = mapper.writeValueAsBytes(
            new TenantDirectoryBatchQueryResponse(tenantDirRepo.findByIds(req.tenantIds())));
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, json.length);
        try (OutputStream os = exchange.getResponseBody()) {
          os.write(json);
        }
      } catch (Exception ex) {
        byte[] err = "{\"code\":\"TENANT_UNAVAILABLE\"}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(503, err.length);
        try (OutputStream os = exchange.getResponseBody()) {
          os.write(err);
        }
      }
    });
    server.start();

    LettuceConnectionFactory redisFactory = new LettuceConnectionFactory(
        new RedisStandaloneConfiguration(redisHost, Integer.parseInt(redisPortStr)));
    redisFactory.afterPropertiesSet();
    try {
      StringRedisTemplate redisTemplate = new StringRedisTemplate(redisFactory);
      redisTemplate.afterPropertiesSet();
      RedisAuthSessionStore sessionStore = new RedisAuthSessionStore(redisTemplate);

      String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
      NimbusJwtDecoder jwtDecoder = NimbusJwtDecoder.withJwkSetUri(baseUrl + "/.well-known/jwks.json").build();
      HttpTenantDirectoryClient dirClient = new HttpTenantDirectoryClient(
          HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build(),
          baseUrl, Duration.ofSeconds(2));

      AuthService authService = new AuthService(
          new JdbcAuthRepository(ds),
          dirClient,
          new JwtTokenIssuer(keyService, "https://iam.alop.it", "alop-api", Clock.systemUTC()),
          jwtDecoder,
          sessionStore,
          "https://iam.alop.it",
          "alop-api",
          Duration.ofMinutes(15),
          Clock.systemUTC());

      JwtMembershipAuthenticator membershipAuth = new JwtMembershipAuthenticator(
          jwtDecoder, new JdbcMembershipAuthority(ds),
          "https://iam.alop.it", "alop-api", Clock.systemUTC(), sessionStore, true);

      // 1. Login -> RS256 token signed by DB-encrypted key it-k1
      AuthService.LoginResult login1 = authService.login("auth_alice", "AlopLogin#2026", "auth-demo");
      assertNotNull(login1.token());
      assertEquals("auth-demo", login1.memberships().get(0).tenantCode());

      // 2. /auth/me & /membership/verify succeed
      AuthService.CurrentUserResult me = authService.currentUser(login1.token());
      assertEquals("auth_alice", me.username());
      assertTrue(me.permissions().contains("asset:read"));
      TenantContext verified = membershipAuth.authenticate(login1.token(), 9101L);
      assertEquals(9501L, verified.userId());

      // 3. Rotate key it-k1 -> it-k2 (it-k1 becomes VERIFY_ONLY): both old and new tokens verify
      keyService.rotateActiveKey("it-k2");
      AuthService.LoginResult login2 = authService.login("auth_alice", "AlopLogin#2026", null);
      assertEquals(9501L, membershipAuth.authenticate(login1.token(), 9101L).userId());
      assertEquals(9501L, membershipAuth.authenticate(login2.token(), 9101L).userId());

      // 4. Logout login2 -> immediately rejected by /auth/me and /membership/verify
      authService.logout(login2.token());
      assertThrows(BusinessException.class, () -> authService.currentUser(login2.token()));
      assertThrows(BusinessException.class, () -> membershipAuth.authenticate(login2.token(), 9101L));

      // 5. Retire it-k1 -> fresh JWKS decoder rejects login1
      keyService.retireKey("it-k1");
      NimbusJwtDecoder freshDecoder = NimbusJwtDecoder.withJwkSetUri(baseUrl + "/.well-known/jwks.json").build();
      JwtMembershipAuthenticator freshAuth = new JwtMembershipAuthenticator(
          freshDecoder, new JdbcMembershipAuthority(ds),
          "https://iam.alop.it", "alop-api", Clock.systemUTC(), sessionStore, true);
      assertThrows(BusinessException.class, () -> freshAuth.authenticate(login1.token(), 9101L));

      // 6. Redis outage -> fail-closed AuthSessionUnavailableException
      LettuceConnectionFactory badRedis = new LettuceConnectionFactory(
          new RedisStandaloneConfiguration("127.0.0.1", 1));
      badRedis.afterPropertiesSet();
      try {
        StringRedisTemplate badTemplate = new StringRedisTemplate(badRedis);
        badTemplate.afterPropertiesSet();
        RedisAuthSessionStore badStore = new RedisAuthSessionStore(badTemplate);
        assertThrows(AuthSessionUnavailableException.class, () -> badStore.find("any-jti"));
      } finally {
        badRedis.destroy();
      }
    } finally {
      redisFactory.destroy();
      server.stop(0);
    }
  }
}
