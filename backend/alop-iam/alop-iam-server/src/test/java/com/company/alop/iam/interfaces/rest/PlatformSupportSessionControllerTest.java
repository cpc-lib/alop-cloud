package com.company.alop.iam.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.company.alop.iam.application.service.PlatformAuthorizationService;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PlatformSupportSessionControllerTest {

  @Test
  void createsTimeBoxedSupportSessionWhenPlatformPermissionGranted() {
    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    PlatformAuthorizationService auth = (token, perm) -> new PlatformAuthorizationDecision(42L, perm);
    bf.addBean("platformAuth", auth);
    PlatformSupportSessionController controller = new PlatformSupportSessionController(
        bf.getBeanProvider(PlatformAuthorizationService.class));

    ResponseEntity<Map<String, Object>> resp = controller.createSupportSession(
        "Bearer valid-token",
        new PlatformSupportSessionController.CreateSupportSessionReq(
            10L, "ticket-123", Instant.now().plusSeconds(3600), "INC-123"),
        "trace-1");
    assertEquals(HttpStatus.OK, resp.getStatusCode());
    assertEquals("0", resp.getBody().get("code"));
  }
}
