package cc.ivera.alop.payment.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.PaymentService;
import java.math.BigDecimal;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PaymentV1ControllerTest {

  @Test
  void blocksForgedAdminCallbackEndpointWith403() {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:payadmin_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    PaymentV1Controller controller = new PaymentV1Controller(
        new PaymentService(ds), new PaymentLifecycleService(ds));

    ResponseEntity<ApiEnvelope<Object>> resp = controller.callback(
        new TenantContext(10L, 100L, 200L),
        new PaymentV1Controller.CallbackReq(
            "PAY-001", "WECHAT", "WX-FAKE", new BigDecimal("0.01"), "CNY", true, "fake-hash"),
        "trace-1");
    assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
    assertEquals("ADMIN_CALLBACK_DISABLED", resp.getBody().code());
  }
}
