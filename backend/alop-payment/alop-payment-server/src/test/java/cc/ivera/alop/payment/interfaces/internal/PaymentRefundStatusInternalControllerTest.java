package cc.ivera.alop.payment.interfaces.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class PaymentRefundStatusInternalControllerTest {

  private static final String TOKEN = "0123456789abcdef0123456789abcdef";

  @Test
  void failsClosedOnMissingOrWrongToken() {
    PaymentRefundStatusInternalController.RefundLookup noop = (tenantId, refundNo) -> {
      throw new BusinessException(PaymentLifecycleService.PAYMENT_NOT_FOUND);
    };
    PaymentRefundStatusInternalController unconfigured =
        new PaymentRefundStatusInternalController(noop, "");
    assertEquals(503, unconfigured.queryRefundStatus(100L, TOKEN, "RF-1").getStatusCode().value());

    PaymentRefundStatusInternalController controller =
        new PaymentRefundStatusInternalController(noop, TOKEN);
    assertEquals(403, controller.queryRefundStatus(100L, null, "RF-1").getStatusCode().value());
    assertEquals(403, controller.queryRefundStatus(100L, "wrong", "RF-1").getStatusCode().value());
  }

  @Test
  void mapsRefundStatesToFinanceSagaOutcomes() {
    Map<String, PaymentLifecycleService.RefundOrderView> refunds = Map.of(
        "RF-OK", new PaymentLifecycleService.RefundOrderView(
            "RF-OK", "PAY-1", new BigDecimal("50.00"), "CNY", "SUCCEEDED", "PR-1"),
        "RF-UNK", new PaymentLifecycleService.RefundOrderView(
            "RF-UNK", "PAY-1", new BigDecimal("50.00"), "CNY", "UNKNOWN", null),
        "RF-FAIL", new PaymentLifecycleService.RefundOrderView(
            "RF-FAIL", "PAY-1", new BigDecimal("50.00"), "CNY", "FAILED", null));

    PaymentRefundStatusInternalController controller = new PaymentRefundStatusInternalController(
        (tenantId, refundNo) -> {
          PaymentLifecycleService.RefundOrderView view = refunds.get(refundNo);
          if (view == null || tenantId != 100L) {
            throw new BusinessException(PaymentLifecycleService.PAYMENT_NOT_FOUND);
          }
          return view;
        },
        TOKEN);

    ResponseEntity<PaymentRefundStatusInternalController.RefundOutcomeResponse> ok =
        controller.queryRefundStatus(100L, TOKEN, "RF-OK");
    assertEquals(200, ok.getStatusCode().value());
    assertEquals("CONFIRMED", ok.getBody().outcome());

    ResponseEntity<PaymentRefundStatusInternalController.RefundOutcomeResponse> unk =
        controller.queryRefundStatus(100L, TOKEN, "RF-UNK");
    assertEquals(200, unk.getStatusCode().value());
    assertEquals("UNKNOWN", unk.getBody().outcome());

    ResponseEntity<PaymentRefundStatusInternalController.RefundOutcomeResponse> fail =
        controller.queryRefundStatus(100L, TOKEN, "RF-FAIL");
    assertEquals(200, fail.getStatusCode().value());
    assertEquals("FAILED", fail.getBody().outcome());

    ResponseEntity<PaymentRefundStatusInternalController.RefundOutcomeResponse> missing =
        controller.queryRefundStatus(100L, TOKEN, "RF-404");
    assertEquals(404, missing.getStatusCode().value());
    assertEquals("FAILED", missing.getBody().outcome());
  }
}
