package com.company.alop.iam.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.framework.security.AlopDownstreamSecurityAutoConfiguration;
import com.company.alop.framework.security.DownstreamTenantJwtFilter;
import com.company.alop.iam.application.service.AuthService;
import com.company.alop.iam.application.service.AuthSession;
import com.company.alop.iam.application.service.AuthSessionStore;
import com.company.alop.iam.application.service.JwtMembershipAuthenticator;
import com.company.alop.iam.application.service.TenantDirectoryClient;
import com.company.alop.iam.application.service.TenantRbacService;
import com.company.alop.iam.interfaces.rest.AuthV1Controller;
import com.company.alop.iam.interfaces.rest.TenantRbacV1Controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies {@link AlopDownstreamSecurityAutoConfiguration} coexists cleanly with
 * {@link IamMembershipVerificationConfiguration} and {@link IamAuthConfiguration} inside
 * {@code alop-iam-server} with a single shared {@link JwtDecoder} bean.
 */
class IamDownstreamSecurityCoexistenceTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void iamAndDownstreamSecurityAutoConfigShareSingleJwtDecoderWithoutCollision() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_coexist_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    String testAesKey = Base64.getEncoder().encodeToString(new byte[32]);

    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
      ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("iam-test", Map.ofEntries(
          Map.entry("alop.security.jwt.jwk-set-uri", "https://iam.alop.local/.well-known/jwks.json"),
          Map.entry("alop.security.jwt.issuer", "https://iam.alop.local"),
          Map.entry("alop.security.jwt.audience", "alop-api"),
          Map.entry("alop.security.auth.key-encryption-key", testAesKey),
          Map.entry("alop.security.downstream.jwk-set-uri", "https://iam.alop.local/.well-known/jwks.json"),
          Map.entry("alop.security.downstream.issuer", "https://iam.alop.local"),
          Map.entry("alop.security.downstream.audience", "alop-api"),
          Map.entry("alop.security.downstream.public-paths[0]", "/api/admin/v1/auth/login"),
          Map.entry("alop.security.downstream.public-paths[1]", "/api/admin/v1/auth/logout"),
          Map.entry("alop.security.downstream.public-paths[2]", "/api/admin/v1/auth/me"))));
      ctx.registerBean(DataSource.class, () -> ds);
      ctx.registerBean(TenantDirectoryClient.class, () -> ids -> Map.of());
      ctx.registerBean(AuthSessionStore.class, () -> new AuthSessionStore() {
        @Override public void save(AuthSession session, Duration ttl) {}
        @Override public Optional<AuthSession> find(String sessionId) { return Optional.empty(); }
        @Override public void revoke(String sessionId) {}
      });
      ctx.register(
          IamMembershipVerificationConfiguration.class,
          IamAuthConfiguration.class,
          AlopDownstreamSecurityAutoConfiguration.class);
      ctx.refresh();

      assertEquals(1, ctx.getBeansOfType(JwtDecoder.class).size());
      assertTrue(ctx.containsBean("iamJwtDecoder"));
      assertEquals(1, ctx.getBeansOfType(AuthService.class).size());
      assertEquals(1, ctx.getBeansOfType(JwtMembershipAuthenticator.class).size());
      assertEquals(1, ctx.getBeansOfType(DownstreamTenantJwtFilter.class).size());
      assertEquals(1, ctx.getBeansOfType(FilterRegistrationBean.class).size());

      DownstreamTenantJwtFilter filter = ctx.getBean(DownstreamTenantJwtFilter.class);
      MockMvc mvc = MockMvcBuilders.standaloneSetup(
              new AuthV1Controller(ctx.getBean(AuthService.class)),
              new TenantRbacV1Controller(ctx.getBean(TenantRbacService.class)))
          .addFilters(filter)
          .build();

      // Public /api/admin/v1/auth/login bypasses tenant-JWT filter and reaches AuthV1Controller validation (400)
      MvcResult loginRes = mvc.perform(post("/api/admin/v1/auth/login")
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}"))
          .andExpect(status().isBadRequest())
          .andReturn();
      assertEquals("INVALID_REQUEST", mapper.readTree(loginRes.getResponse().getContentAsString()).path("code").asText());

      // Protected /api/admin/v1/users without JWT is blocked fail-closed with 401
      MvcResult protectedRes = mvc.perform(get("/api/admin/v1/users"))
          .andExpect(status().isUnauthorized())
          .andReturn();
      assertEquals("TENANT_CONTEXT_REQUIRED", mapper.readTree(protectedRes.getResponse().getContentAsString()).path("code").asText());
    }
  }
}
