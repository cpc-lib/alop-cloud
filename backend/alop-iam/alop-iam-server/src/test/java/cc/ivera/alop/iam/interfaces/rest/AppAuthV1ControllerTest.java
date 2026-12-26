package cc.ivera.alop.iam.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.iam.application.service.AuthRepository;
import cc.ivera.alop.iam.application.service.AuthService;
import cc.ivera.alop.iam.application.service.AuthSessionStore;
import cc.ivera.alop.iam.application.service.JwtTokenIssuer;
import cc.ivera.alop.iam.application.service.MiniAppOAuthPort;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppAuthV1ControllerTest {

  private static AppAuthV1Controller emptyController() {
    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    return new AppAuthV1Controller(
        bf.getBeanProvider(AuthService.class),
        bf.getBeanProvider(AuthRepository.class),
        bf.getBeanProvider(JwtTokenIssuer.class),
        bf.getBeanProvider(AuthSessionStore.class),
        bf.getBeanProvider(DataSource.class));
  }

  @Test
  void loginRejectsMissingCredentials() {
    ResponseEntity<ApiEnvelope<AuthService.LoginResult>> resp = emptyController().login(null, "trace-1");
    assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
    assertEquals("INVALID_REQUEST", resp.getBody().code());
  }

  @Test
  void loginRejectsUnverifiedOAuthCodeAndMissingPassword() {
    ResponseEntity<ApiEnvelope<AuthService.LoginResult>> codeOnly = emptyController().login(
        new AppAuthV1Controller.AppLoginReq("alice", null, null, null, null, null), "trace-code");
    assertEquals(HttpStatus.NOT_IMPLEMENTED, codeOnly.getStatusCode());
    assertEquals("OAUTH_PROVIDER_NOT_CONFIGURED", codeOnly.getBody().code());

    ResponseEntity<ApiEnvelope<AuthService.LoginResult>> noPwd = emptyController().login(
        new AppAuthV1Controller.AppLoginReq(null, null, null, null, "alice", "   "), "trace-nopwd");
    assertEquals(HttpStatus.BAD_REQUEST, noPwd.getStatusCode());
    assertEquals("INVALID_REQUEST", noPwd.getBody().code());

    // Custom MiniAppOAuthPort plugged in without AuthService still fails closed with 503 (never mints unverified JWT)
    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    bf.addBean("oauthPort", (MiniAppOAuthPort) new MiniAppOAuthPort() {
      @Override
      public String provider() {
        return "WECHAT";
      }

      @Override
      public VerifiedExternalIdentity exchangeCode(ExchangeRequest request) {
        return new VerifiedExternalIdentity("WECHAT", "wx-app", "oid-1", null, 42L);
      }
    });
    AppAuthV1Controller withOAuth = new AppAuthV1Controller(
        bf.getBeanProvider(AuthService.class),
        bf.getBeanProvider(AuthRepository.class),
        bf.getBeanProvider(JwtTokenIssuer.class),
        bf.getBeanProvider(AuthSessionStore.class),
        bf.getBeanProvider(DataSource.class),
        bf.getBeanProvider(MiniAppOAuthPort.class));
    ResponseEntity<ApiEnvelope<AuthService.LoginResult>> res = withOAuth.login(
        new AppAuthV1Controller.AppLoginReq("valid-code", null, null, null, null, null), "trace-oauth");
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatusCode());
    assertEquals("IAM_UNAVAILABLE", res.getBody().code());
  }

  @Test
  void meReturnsActorWhenTenantContextPresent() {
    TenantContext actor = new TenantContext(10L, 200L, 300L);
    ResponseEntity<ApiEnvelope<Object>> resp = emptyController().me(new HttpHeaders(), actor, "trace-2");
    assertEquals(HttpStatus.OK, resp.getStatusCode());
    assertEquals("0", resp.getBody().code());
    AppAuthV1Controller.AppMeFallback data = (AppAuthV1Controller.AppMeFallback) resp.getBody().data();
    assertEquals(300L, data.userId());
    assertEquals(10L, data.tenantId());
  }

  @Test
  void updateMeReturnsUpdatedProfileWhenTenantContextPresent() {
    TenantContext actor = new TenantContext(10L, 200L, 300L);
    ResponseEntity<ApiEnvelope<AppAuthV1Controller.UpdateAppProfileResponse>> resp = emptyController().updateMe(
        new HttpHeaders(),
        actor,
        new AppAuthV1Controller.UpdateAppProfileReq("Alice Park", null, null, null),
        "trace-3");
    assertEquals(HttpStatus.OK, resp.getStatusCode());
    AppAuthV1Controller.UpdateAppProfileResponse data = resp.getBody().data();
    assertEquals("Alice Park", data.displayName());
  }
}
