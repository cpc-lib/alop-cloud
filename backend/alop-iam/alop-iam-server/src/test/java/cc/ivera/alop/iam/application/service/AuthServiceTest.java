package cc.ivera.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcAuthRepository;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import cc.ivera.alop.iam.interfaces.rest.AuthV1Controller;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AuthServiceTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void loginMeAndLogoutRevocationFlow() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_auth_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    String hash = new BCryptPasswordEncoder().encode("Secret#2026");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE platform_user (id BIGINT PRIMARY KEY, username VARCHAR(128) NOT NULL, password_hash VARCHAR(255) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE tenant_user_membership (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, user_id BIGINT NOT NULL, display_name VARCHAR(128), primary_org_id BIGINT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE role (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, role_code VARCHAR(64) NOT NULL, role_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE permission (id BIGINT PRIMARY KEY, permission_code VARCHAR(128) NOT NULL, permission_name VARCHAR(128) NOT NULL, module_code VARCHAR(64) NOT NULL)");
      st.execute("CREATE TABLE role_permission (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE user_role (tenant_id BIGINT NOT NULL, membership_id BIGINT NOT NULL, role_id BIGINT NOT NULL)");
      st.execute("CREATE TABLE iam_signing_key (kid VARCHAR(64) PRIMARY KEY, algorithm VARCHAR(16) NOT NULL, public_key_pem TEXT NOT NULL, private_key_ciphertext TEXT NOT NULL, status VARCHAR(16) NOT NULL, created_at TIMESTAMP NOT NULL, activated_at TIMESTAMP NULL, retired_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("INSERT INTO platform_user VALUES (1001, 'alice', '" + hash + "', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership (id, tenant_id, user_id, display_name, status) VALUES (5001, 2001, 1001, 'Alice Ops', 'ACTIVE')");
      st.execute("INSERT INTO tenant_user_membership (id, tenant_id, user_id, display_name, status) VALUES (5002, 2002, 1001, 'Alice Beta', 'ACTIVE')");
      st.execute("INSERT INTO role VALUES (3001, 2001, 'TENANT_ADMIN', 'Tenant Admin', 'ACTIVE')");
      st.execute("INSERT INTO role VALUES (3002, 2002, 'VIEWER', 'Viewer', 'ACTIVE')");
      st.execute("INSERT INTO permission VALUES (4001, 'iam:user:read', 'Read Users', 'iam')");
      st.execute("INSERT INTO permission VALUES (4002, 'asset:view', 'View Assets', 'asset')");
      st.execute("INSERT INTO role_permission VALUES (3001, 4001)");
      st.execute("INSERT INTO role_permission VALUES (3002, 4002)");
      st.execute("INSERT INTO user_role VALUES (2001, 5001, 3001)");
      st.execute("INSERT INTO user_role VALUES (2002, 5002, 3002)");
    }

    byte[] masterKey = new byte[32];
    new SecureRandom().nextBytes(masterKey);
    IamSigningKeyService keyService = new IamSigningKeyService(
        new JdbcIamSigningKeyRepository(ds),
        new AesGcmPrivateKeyCipher(Base64.getEncoder().encodeToString(masterKey)));
    keyService.generateAndStoreActiveKey("k1");

    JWKSet jwkSet = JWKSet.parse(keyService.exportPublicJwkSet());
    DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(
        com.nimbusds.jose.JWSAlgorithm.RS256, new ImmutableJWKSet<>(jwkSet)));
    NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);

    Map<String, AuthSession> sessions = new ConcurrentHashMap<>();
    AuthSessionStore sessionStore = new AuthSessionStore() {
      @Override public void save(AuthSession s, Duration ttl) { sessions.put(s.sessionId(), s); }
      @Override public Optional<AuthSession> find(String id) { return Optional.ofNullable(sessions.get(id)); }
      @Override public void revoke(String id) { sessions.remove(id); }
    };
    TenantDirectoryClient dirClient = ids -> Map.of(
        2001L, new TenantDirectoryItem(2001L, "acme", "Acme Corp", "ACTIVE"),
        2002L, new TenantDirectoryItem(2002L, "beta", "Beta Corp", "ACTIVE"));

    AuthService service = new AuthService(
        new JdbcAuthRepository(ds),
        dirClient,
        new JwtTokenIssuer(keyService, "https://iam.alop.local", "alop-api", Clock.systemUTC()),
        decoder,
        sessionStore,
        "https://iam.alop.local",
        "alop-api",
        Duration.ofMinutes(30),
        Clock.systemUTC());
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthV1Controller(service)).build();

    // 1. Wrong password & non-existent user -> 401; oversized input -> 400
    mvc.perform(post("/api/admin/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"alice\",\"password\":\"wrong\"}"))
        .andExpect(status().isUnauthorized());

    mvc.perform(post("/api/admin/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"ghost_user\",\"password\":\"Secret#2026\"}"))
        .andExpect(status().isUnauthorized());

    mvc.perform(post("/api/admin/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"" + "a".repeat(129) + "\",\"password\":\"Secret#2026\"}"))
        .andExpect(status().isBadRequest());

    // 2. Valid login -> 200 with RS256 token & memberships
    MvcResult loginRes = mvc.perform(post("/api/admin/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"account\":\"alice\",\"password\":\"Secret#2026\"}"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode loginJson = mapper.readTree(loginRes.getResponse().getContentAsString());
    String token = loginJson.path("data").path("token").asText();
    assertNotNull(token);
    assertEquals("Bearer", loginJson.path("data").path("tokenType").asText());
    assertEquals("acme", loginJson.path("data").path("memberships").get(0).path("tenantCode").asText());

    // 3. /auth/me -> 200 with permissions
    MvcResult meRes = mvc.perform(get("/api/admin/v1/auth/me")
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode meJson = mapper.readTree(meRes.getResponse().getContentAsString());
    assertEquals("alice", meJson.path("data").path("username").asText());
    assertEquals("iam:user:read", meJson.path("data").path("permissions").get(0).asText());

    // 4. /auth/switch-tenant -> issues tenant 2002 token, revokes old token, swaps permissions
    MvcResult switchRes = mvc.perform(post("/api/admin/v1/auth/switch-tenant")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + token)
            .content("{\"tenantId\":2002}"))
        .andExpect(status().isOk())
        .andReturn();
    String switchedToken = mapper.readTree(switchRes.getResponse().getContentAsString()).path("data").path("token").asText();
    // Old token immediately revoked
    mvc.perform(get("/api/admin/v1/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized());
    // New token returns Beta permissions
    MvcResult switchedMe = mvc.perform(get("/api/admin/v1/auth/me").header("Authorization", "Bearer " + switchedToken))
        .andExpect(status().isOk())
        .andReturn();
    assertEquals("asset:view", mapper.readTree(switchedMe.getResponse().getContentAsString()).path("data").path("permissions").get(0).asText());

    // 5. /auth/logout -> 200, then /auth/me immediately 401
    mvc.perform(post("/api/admin/v1/auth/logout")
            .header("Authorization", "Bearer " + switchedToken))
        .andExpect(status().isOk());
    mvc.perform(get("/api/admin/v1/auth/me")
            .header("Authorization", "Bearer " + switchedToken))
        .andExpect(status().isUnauthorized());
  }
}
