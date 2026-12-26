package cc.ivera.alop.ap.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.ap.application.service.PaymentWithdrawBridgePort;
import cc.ivera.alop.ap.infrastructure.integration.HttpPaymentWithdrawBridgeAdapter;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class ApWithdrawBridgeControllerTest {

  @Test
  void failsClosedWhenUnconfiguredAndForwardsTenantDirectCredentialRef() {
    TenantContext actor = new TenantContext(100L, 9001L, 1L);
    ApWithdrawBridgeController.CreateWithdrawFromApReq req =
        new ApWithdrawBridgeController.CreateWithdrawFromApReq(
            5002L, "TECHNICIAN_COMMISSION", "WECHAT_TRANSFER", "TENANT_DIRECT",
            "secret://tenant/100/wechat", new BigDecimal("320.00"), "CNY",
            "李师傅", "wx-openid-1234", null);

    // Unconfigured HTTP adapter must fail closed with 503
    ApWithdrawBridgeController unconfigured =
        new ApWithdrawBridgeController(new HttpPaymentWithdrawBridgeAdapter("", ""));
    ResponseEntity<ApiEnvelope<PaymentWithdrawBridgePort.CreateWithdrawBridgeRes>> denied = unconfigured.createWithdraw(actor, 77L, req, "trace-1");
    assertEquals(503, denied.getStatusCode().value());

    // Configured port receives exact TENANT_DIRECT credentialRef & AP-WD-{requestId}
    AtomicReference<PaymentWithdrawBridgePort.CreateWithdrawBridgeReq> captured = new AtomicReference<>();
    ApWithdrawBridgeController wired = new ApWithdrawBridgeController(r -> {
      captured.set(r);
      return new PaymentWithdrawBridgePort.CreateWithdrawBridgeRes(r.withdrawNo(), "SUBMITTED_TO_PAYMENT", null);
    });
    ResponseEntity<ApiEnvelope<PaymentWithdrawBridgePort.CreateWithdrawBridgeRes>> ok = wired.createWithdraw(actor, 77L, req, "trace-2");
    assertEquals(200, ok.getStatusCode().value());
    assertEquals("AP-WD-77", captured.get().withdrawNo());
    assertEquals("secret://tenant/100/wechat", captured.get().credentialRef());
    assertEquals(100L, captured.get().tenantId());
    assertEquals("TECHNICIAN_COMMISSION", captured.get().sourceType());
  }
}
