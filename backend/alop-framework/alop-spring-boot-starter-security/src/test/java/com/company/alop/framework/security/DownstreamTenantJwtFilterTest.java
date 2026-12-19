package com.company.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.framework.common.tenant.TenantContext;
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
import jakarta.servlet.http.HttpServletRequest;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

class DownstreamTenantJwtFilterTest {

  private static final String ISSUER = "https://iam.alop.local";
  private static final String AUDIENCE = "alop-api";
  private static RSAPrivateKey privateKey;
  private static NimbusJwtDecoder decoder;
  private final ObjectMapper mapper = new ObjectMapper();

  @BeforeAll
  static void setUpKeys() throws Exception {
    KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
    gen.initialize(2048);
    KeyPair kp = gen.generateKeyPair();
    privateKey = (RSAPrivateKey) kp.getPrivate();
    RSAKey jwk = new RSAKey.Builder((RSAPublicKey) kp.getPublic())
        .keyID("test-k1")
        .algorithm(JWSAlgorithm.RS256)
        .build();
    DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, new ImmutableJWKSet<>(new JWKSet(jwk))));
    decoder = new NimbusJwtDecoder(processor);
    decoder.setClaimSetConverter(AlopDownstreamSecurityAutoConfiguration.claimSetConverter());
  }

  @RestController
  static class EchoController {
    @GetMapping("/api/admin/v1/echo")
    Map<String, Object> echo(
        @RequestAttribute(DownstreamTenantJwtFilter.TENANT_CONTEXT_ATTRIBUTE) TenantContext ctx,
        HttpServletRequest req) {
      TenantContext holder = TenantContextHolder.require();
      assertEquals(ctx.tenantId(), holder.tenantId());
      assertEquals(ctx.userId(), holder.userId());
      assertEquals(ctx.membershipId(), holder.membershipId());
      return Map.of(
          "tenantId", ctx.tenantId(),
          "userId", ctx.userId(),
          "membershipId", ctx.membershipId(),
          "spoofUser", String.valueOf(req.getHeader("X-User-Id")),
          "spoofMember", String.valueOf(req.getHeader("X-Membership-Id")),
          "spoofAlop", String.valueOf(req.getHeader("X-Alop-Role"))
      );
    }

    @GetMapping("/api/admin/v1/auth/login")
    Map<String, Object> publicLogin(HttpServletRequest req) {
      return Map.of(
          "hasContext", req.getAttribute(DownstreamTenantJwtFilter.TENANT_CONTEXT_ATTRIBUTE) != null,
          "spoofUser", String.valueOf(req.getHeader("X-User-Id"))
      );
    }

    @GetMapping("/api/app/v1/echo")
    Map<String, Object> appEcho(
        @RequestAttribute(DownstreamTenantJwtFilter.TENANT_CONTEXT_ATTRIBUTE) TenantContext ctx) {
      return Map.of("tenantId", ctx.tenantId(), "userId", ctx.userId());
    }

    @GetMapping("/api/admin/v1/boom")
    Map<String, Object> boom() {
      throw new IllegalStateException("downstream-boom");
    }
  }

  private MockMvc buildMvc() {
    DownstreamTenantJwtFilter filter = new DownstreamTenantJwtFilter(
        decoder, ISSUER, AUDIENCE, "/api/admin/",
        List.of("/api/admin/v1/auth/login"), Clock.systemUTC());
    return MockMvcBuilders.standaloneSetup(new EchoController()).addFilters(filter).build();
  }

  private String signToken(JWTClaimsSet claims) throws Exception {
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test-k1").build(), claims);
    jwt.sign(new RSASSASigner(privateKey));
    return jwt.serialize();
  }

  @Test
  void admitsValidRs256TokenScrubsSpoofedHeadersAndCleansUpHolder() throws Exception {
    MockMvc mvc = buildMvc();
    Instant now = Instant.now();
    String token = signToken(new JWTClaimsSet.Builder()
        .issuer(ISSUER)
        .audience(AUDIENCE)
        .subject("1001")
        .claim("tenantId", 100L)
        .claim("membershipId", 42L)
        .expirationTime(Date.from(now.plusSeconds(300)))
        .build()); // intentionally omits optional RFC 7519 iat

    MvcResult res = mvc.perform(get("/api/admin/v1/echo")
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", "100")
            .header("X-User-Id", "99999")
            .header("X-Membership-Id", "88888")
            .header("X-Alop-Role", "SUPER_ADMIN"))
        .andExpect(status().isOk())
        .andReturn();

    JsonNode body = mapper.readTree(res.getResponse().getContentAsString());
    assertEquals(100L, body.path("tenantId").asLong());
    assertEquals(1001L, body.path("userId").asLong());
    assertEquals(42L, body.path("membershipId").asLong());
    assertEquals("null", body.path("spoofUser").asText());
    assertEquals("null", body.path("spoofMember").asText());
    assertEquals("null", body.path("spoofAlop").asText());
    assertTrue(TenantContextHolder.get().isEmpty(), "TenantContextHolder must be cleared after request");
  }

  @Test
  void rejectsCrossTenantMismatchWith403AndInvalidTokensWith401WithoutEcho() throws Exception {
    MockMvc mvc = buildMvc();
    Instant now = Instant.now();
    String validToken = signToken(new JWTClaimsSet.Builder()
        .issuer(ISSUER).audience(AUDIENCE).subject("1001")
        .claim("tenantId", 100L).claim("membershipId", 42L)
        .issueTime(Date.from(now.minusSeconds(10)))
        .expirationTime(Date.from(now.plusSeconds(300)))
        .build());

    // Cross-tenant header mismatch -> 403 TENANT_ACCESS_DENIED
    MvcResult r403 = mvc.perform(get("/api/admin/v1/echo")
            .header("Authorization", "Bearer " + validToken)
            .header("X-Tenant-Id", "200"))
        .andExpect(status().isForbidden())
        .andReturn();
    assertEquals("TENANT_ACCESS_DENIED", mapper.readTree(r403.getResponse().getContentAsString()).path("code").asText());
    assertFalse(r403.getResponse().getContentAsString().contains(validToken));

    // Future nbf -> 401
    String futureNbf = signToken(new JWTClaimsSet.Builder()
        .issuer(ISSUER).audience(AUDIENCE).subject("1001")
        .claim("tenantId", 100L).claim("membershipId", 42L)
        .notBeforeTime(Date.from(now.plusSeconds(60)))
        .expirationTime(Date.from(now.plusSeconds(300)))
        .build());
    MvcResult r401 = mvc.perform(get("/api/admin/v1/echo")
            .header("Authorization", "Bearer " + futureNbf)
            .header("X-Tenant-Id", "100"))
        .andExpect(status().isUnauthorized())
        .andReturn();
    assertEquals("TENANT_CONTEXT_REQUIRED", mapper.readTree(r401.getResponse().getContentAsString()).path("code").asText());
    assertFalse(r401.getResponse().getContentAsString().contains(futureNbf));

    // Future iat -> 401
    String futureIat = signToken(new JWTClaimsSet.Builder()
        .issuer(ISSUER).audience(AUDIENCE).subject("1001")
        .claim("tenantId", 100L).claim("membershipId", 42L)
        .issueTime(Date.from(now.plusSeconds(60)))
        .expirationTime(Date.from(now.plusSeconds(300)))
        .build());
    mvc.perform(get("/api/admin/v1/echo")
            .header("Authorization", "Bearer " + futureIat)
            .header("X-Tenant-Id", "100"))
        .andExpect(status().isUnauthorized());

    // Duplicate Authorization header -> 401
    mvc.perform(get("/api/admin/v1/echo")
            .header("Authorization", "Bearer " + validToken)
            .header("Authorization", "Bearer second")
            .header("X-Tenant-Id", "100"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void exactPublicPathScrubsHeadersAndClearsHolderEvenWhenControllerThrows() throws Exception {
    MockMvc mvc = buildMvc();
    MvcResult pub = mvc.perform(get("/api/admin/v1/auth/login")
            .header("X-User-Id", "spoofed"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode pubJson = mapper.readTree(pub.getResponse().getContentAsString());
    assertFalse(pubJson.path("hasContext").asBoolean());
    assertEquals("null", pubJson.path("spoofUser").asText());

    // Downstream exception propagates untouched and clears TenantContextHolder
    String validToken = signToken(new JWTClaimsSet.Builder()
        .issuer(ISSUER).audience(AUDIENCE).subject("1001")
        .claim("tenantId", 100L).claim("membershipId", 42L)
        .expirationTime(Date.from(Instant.now().plusSeconds(300)))
        .build());
    assertThrows(Exception.class, () -> mvc.perform(get("/api/admin/v1/boom")
        .header("Authorization", "Bearer " + validToken)
        .header("X-Tenant-Id", "100")));
    assertTrue(TenantContextHolder.get().isEmpty());
  }

  @Test
  void defaultProtectedPathPrefixCoversAdminAndAppApiRoutes() throws Exception {
    DownstreamJwtSecurityProperties defaults = new DownstreamJwtSecurityProperties();
    assertEquals("/api/", defaults.getProtectedPathPrefix());

    DownstreamTenantJwtFilter filter = new DownstreamTenantJwtFilter(
        decoder, ISSUER, AUDIENCE, defaults.getProtectedPathPrefix(),
        List.of("/api/admin/v1/auth/login"), Clock.systemUTC());
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new EchoController()).addFilters(filter).build();

    // Unauthenticated /api/app/v1/** must fail closed with 401
    mvc.perform(get("/api/app/v1/echo"))
        .andExpect(status().isUnauthorized());

    // Valid RS256 token + matching X-Tenant-Id populates TenantContext on /api/app/v1/**
    String token = signToken(new JWTClaimsSet.Builder()
        .issuer(ISSUER).audience(AUDIENCE).subject("1001")
        .claim("tenantId", 100L).claim("membershipId", 42L)
        .expirationTime(Date.from(Instant.now().plusSeconds(300)))
        .build());
    MvcResult res = mvc.perform(get("/api/app/v1/echo")
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", "100"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode body = mapper.readTree(res.getResponse().getContentAsString());
    assertEquals(100L, body.path("tenantId").asLong());
    assertEquals(1001L, body.path("userId").asLong());
    assertTrue(TenantContextHolder.get().isEmpty());
  }

  @Test
  void propertiesRejectInsecureUriAndWildcardPublicPaths() {
    DownstreamJwtSecurityProperties props = new DownstreamJwtSecurityProperties();
    props.setJwkSetUri("http://iam.local/.well-known/jwks.json");
    props.setIssuer(ISSUER);
    props.setAudience(AUDIENCE);
    assertThrows(IllegalArgumentException.class, props::validate);

    props.setJwkSetUri("https://iam.local/.well-known/jwks.json");
    props.setPublicPaths(List.of("/api/admin/**"));
    assertThrows(IllegalArgumentException.class, props::validate);

    props.setPublicPaths(List.of("/api/admin/v1/auth/login"));
    props.setJwkTimeout(Duration.ofSeconds(30));
    assertThrows(IllegalArgumentException.class, props::validate);

    props.setJwkTimeout(Duration.ofSeconds(3));
    props.validate();
    assertNull(TenantContextHolder.get().orElse(null));
  }

  @Test
  void traversalAndEncodedPublicPathFailClosedWith401() throws Exception {
    MockMvc mvc = buildMvc();
    mvc.perform(get("/public/../api/admin/v1/echo"))
        .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/v1/auth/%6cogin"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void autoConfigurationWiresFilterReusesExistingJwtDecoderAndFailsFastOnHttp() {
    // 1. Valid HTTPS config registers decoder + filter + registration bean
    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
          "alop.security.downstream.jwk-set-uri", "https://iam.alop.local/.well-known/jwks.json",
          "alop.security.downstream.issuer", ISSUER,
          "alop.security.downstream.audience", AUDIENCE,
          "alop.security.downstream.public-paths[0]", "/api/admin/v1/auth/login")));
      ctx.register(AlopDownstreamSecurityAutoConfiguration.class);
      ctx.refresh();
      assertEquals(1, ctx.getBeansOfType(JwtDecoder.class).size());
      assertEquals(1, ctx.getBeansOfType(DownstreamTenantJwtFilter.class).size());
      assertEquals(1, ctx.getBeansOfType(FilterRegistrationBean.class).size());
    }

    // 2. Existing JwtDecoder bean (e.g. alop-iam-server's iamJwtDecoder) is reused without collision
    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
          "alop.security.downstream.jwk-set-uri", "https://iam.alop.local/.well-known/jwks.json",
          "alop.security.downstream.issuer", ISSUER,
          "alop.security.downstream.audience", AUDIENCE)));
      ctx.registerBean("iamJwtDecoder", JwtDecoder.class, () -> decoder);
      ctx.register(AlopDownstreamSecurityAutoConfiguration.class);
      ctx.refresh();
      assertEquals(1, ctx.getBeansOfType(JwtDecoder.class).size());
      assertTrue(ctx.containsBean("iamJwtDecoder"));
      assertEquals(1, ctx.getBeansOfType(DownstreamTenantJwtFilter.class).size());
    }

    // 3. Insecure http:// JWKS URI fails fast at context startup
    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
          "alop.security.downstream.jwk-set-uri", "http://iam.alop.local/.well-known/jwks.json",
          "alop.security.downstream.issuer", ISSUER,
          "alop.security.downstream.audience", AUDIENCE)));
      ctx.register(AlopDownstreamSecurityAutoConfiguration.class);
      assertThrows(BeanCreationException.class, ctx::refresh);
    }

    // 4. enabled=false skips filter registration cleanly
    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
          "alop.security.downstream.enabled", "false",
          "alop.security.downstream.jwk-set-uri", "https://iam.alop.local/.well-known/jwks.json",
          "alop.security.downstream.issuer", ISSUER,
          "alop.security.downstream.audience", AUDIENCE)));
      ctx.register(AlopDownstreamSecurityAutoConfiguration.class);
      ctx.refresh();
      assertTrue(ctx.getBeansOfType(DownstreamTenantJwtFilter.class).isEmpty());
    }
  }
}
