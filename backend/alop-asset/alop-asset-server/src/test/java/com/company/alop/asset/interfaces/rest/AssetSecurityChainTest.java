package com.company.alop.asset.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.PermissionDataScopeInterceptor;
import com.company.alop.framework.security.AlopDownstreamSecurityAutoConfiguration;
import com.company.alop.framework.security.DownstreamTenantJwtFilter;
import com.company.alop.framework.security.TenantContextHolder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * End-to-end Servlet filter + controller security chain test proving ADR-002 independent RS256 JWT
 * verification populates {@code alop.tenantContext} for {@link AssetV1Controller} and scrubs spoofed headers.
 */
class AssetSecurityChainTest {

  private static final String ISSUER = "https://iam.alop.local";
  private static final String AUDIENCE = "alop-api";
  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void jwtFilterFeedsAssetV1ControllerAndBlocksUnauthorizedOrCrossTenantRequests() throws Exception {
    KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
    gen.initialize(2048);
    KeyPair kp = gen.generateKeyPair();
    RSAPrivateKey privateKey = (RSAPrivateKey) kp.getPrivate();
    RSAKey jwk = new RSAKey.Builder((RSAPublicKey) kp.getPublic())
        .keyID("asset-k1").algorithm(JWSAlgorithm.RS256).build();
    DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(
        new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, new ImmutableJWKSet<>(new JWKSet(jwk))));
    NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
    decoder.setClaimSetConverter(AlopDownstreamSecurityAutoConfiguration.claimSetConverter());

    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_sec_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE asset (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_code VARCHAR(64) NOT NULL, asset_name VARCHAR(128) NOT NULL, asset_type VARCHAR(32) NOT NULL, ownership_type VARCHAR(32) NOT NULL, operation_mode VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, management_team_id BIGINT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0)");
    }

    AtomicLong ids = new AtomicLong(1000L);
    AssetHierarchyService service = new AssetHierarchyService(new JdbcAssetRepository(ds), ids::incrementAndGet, Clock.systemUTC());
    AssetV1Controller controller = new AssetV1Controller(service);
    DownstreamTenantJwtFilter filter = new DownstreamTenantJwtFilter(
        decoder, ISSUER, AUDIENCE, "/api/admin/", List.of(), Clock.systemUTC());
    MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
        .addFilters(filter)
        .addInterceptors(new PermissionDataScopeInterceptor())
        .build();

    Instant now = Instant.now();
    SignedJWT signed = new SignedJWT(
        new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("asset-k1").build(),
        new JWTClaimsSet.Builder()
            .issuer(ISSUER).audience(AUDIENCE).subject("1001")
            .claim("tenantId", 100L).claim("membershipId", 42L)
            .claim("permissions", List.of("asset:edit"))
            .claim("dataScope", "ORG_AND_SUB")
            .claim("orgId", 77L)
            .issueTime(Date.from(now.minusSeconds(5)))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .build());
    signed.sign(new RSASSASigner(privateKey));
    String token = signed.serialize();

    SignedJWT readOnlySigned = new SignedJWT(
        new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("asset-k1").build(),
        new JWTClaimsSet.Builder()
            .issuer(ISSUER).audience(AUDIENCE).subject("1002")
            .claim("tenantId", 100L).claim("membershipId", 43L)
            .claim("permissions", List.of("asset:view"))
            .claim("dataScope", "SELF")
            .issueTime(Date.from(now.minusSeconds(5)))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .build());
    readOnlySigned.sign(new RSASSASigner(privateKey));
    String readOnlyToken = readOnlySigned.serialize();

    String payload = """
        {"assetCode":"TOWER-SEC","assetName":"Security Tower","assetType":"OFFICE",
         "ownershipType":"OWNED","operationMode":"SELF_OPERATED","managementTeamId":7}
        """;

    // 1. Valid RS256 JWT + matching X-Tenant-Id succeeds and ignores spoofed X-User-Id
    MvcResult ok = mvc.perform(post("/api/admin/v1/assets")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", "100")
            .header("X-User-Id", "99999")
            .content(payload))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode okJson = mapper.readTree(ok.getResponse().getContentAsString());
    assertEquals("0", okJson.path("code").asText());
    assertEquals("DRAFT", okJson.path("data").path("status").asText());
    assertEquals(100L, okJson.path("data").path("tenantId").asLong());
    long createdAssetId = okJson.path("data").path("id").asLong();
    assertTrue(TenantContextHolder.get().isEmpty());

    try (Connection conn = ds.getConnection();
         PreparedStatement ps = conn.prepareStatement("SELECT created_by FROM asset WHERE id = ?")) {
      ps.setLong(1, createdAssetId);
      try (ResultSet rs = ps.executeQuery()) {
        assertTrue(rs.next());
        assertEquals(1001L, rs.getLong("created_by"));
      }
    }

    // 2. Missing Authorization -> 401 TENANT_CONTEXT_REQUIRED
    MvcResult r401 = mvc.perform(post("/api/admin/v1/assets")
            .contentType(MediaType.APPLICATION_JSON)
            .header("X-Tenant-Id", "100")
            .content(payload))
        .andExpect(status().isUnauthorized())
        .andReturn();
    assertEquals("TENANT_CONTEXT_REQUIRED", mapper.readTree(r401.getResponse().getContentAsString()).path("code").asText());

    // 3. Cross-tenant X-Tenant-Id -> 403 TENANT_ACCESS_DENIED
    MvcResult r403 = mvc.perform(post("/api/admin/v1/assets")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", "200")
            .content(payload))
        .andExpect(status().isForbidden())
        .andReturn();
    assertEquals("TENANT_ACCESS_DENIED", mapper.readTree(r403.getResponse().getContentAsString()).path("code").asText());

    // 4. Valid tenant JWT lacking required 'asset:edit' permission -> 403 TENANT_ACCESS_DENIED
    MvcResult rbac403 = mvc.perform(post("/api/admin/v1/assets")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Authorization", "Bearer " + readOnlyToken)
            .header("X-Tenant-Id", "100")
            .content(payload))
        .andExpect(status().isForbidden())
        .andReturn();
    assertEquals("TENANT_ACCESS_DENIED", mapper.readTree(rbac403.getResponse().getContentAsString()).path("code").asText());
    assertTrue(DataScopeContextHolder.get().isEmpty());
  }
}
