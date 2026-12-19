package com.company.alop.iam.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import com.company.alop.iam.application.service.SupportSessionStore;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PlatformSupportSessionControllerTest {

  @Test
  void createsAndRevokesSupportSessionViaDurableStoreAndFailsClosedWithoutStore() {
    StaticListableBeanFactory noStoreBf = new StaticListableBeanFactory();
    PlatformAuthorizationService auth = (token, perm) -> new PlatformAuthorizationDecision(42L, perm);
    noStoreBf.addBean("platformAuth", auth);
    PlatformSupportSessionController failClosed = new PlatformSupportSessionController(
        noStoreBf.getBeanProvider(PlatformAuthorizationService.class),
        noStoreBf.getBeanProvider(SupportSessionStore.class));
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failClosed.createSupportSession(
        "Bearer valid-token",
        new PlatformSupportSessionController.CreateSupportSessionReq(
            10L, "ticket-123", Instant.now().plusSeconds(3600), "INC-123"),
        "trace-0").getStatusCode());

    AtomicBoolean active = new AtomicBoolean(false);
    SupportSessionStore store = new SupportSessionStore() {
      @Override
      public StoredSupportSession create(long staffUserId, long tenantId, String reason, String scope, Instant expiresAt) {
        active.set(true);
        return new StoredSupportSession("9001", tenantId, staffUserId, "ACTIVE", reason, scope, expiresAt, Instant.now());
      }

      @Override
      public boolean revoke(String sessionId) {
        return "9001".equals(sessionId) && active.compareAndSet(true, false);
      }
    };

    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    bf.addBean("platformAuth", auth);
    bf.addBean("supportStore", store);
    PlatformSupportSessionController controller = new PlatformSupportSessionController(
        bf.getBeanProvider(PlatformAuthorizationService.class),
        bf.getBeanProvider(SupportSessionStore.class));

    ResponseEntity<Map<String, Object>> resp = controller.createSupportSession(
        "Bearer valid-token",
        new PlatformSupportSessionController.CreateSupportSessionReq(
            10L, "ticket-123", Instant.now().plusSeconds(3600), "INC-123"),
        "trace-1");
    assertEquals(HttpStatus.OK, resp.getStatusCode());
    assertEquals("0", resp.getBody().get("code"));

    assertEquals(HttpStatus.OK, controller.revokeSupportSession("Bearer valid-token", "9001", "t2").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.revokeSupportSession("Bearer valid-token", "9001", "t3").getStatusCode());
  }
}
