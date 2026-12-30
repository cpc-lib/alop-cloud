package cc.ivera.alop.ap.interfaces.rest;

import cc.ivera.alop.ap.application.service.ApPayableService;
import cc.ivera.alop.ap.application.service.PaymentWithdrawBridgePort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bridges approved AP payment requests (external technician commissions / owner settlements)
 * into alop-payment withdraw_order records.
 */
@RestController
@DataScope(resourceType = "AP")
@RequestMapping("/api/admin/v1/ap/payment-requests")
public class ApWithdrawBridgeController {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final PaymentWithdrawBridgePort bridgePort;
  private final ApPayableService apPayableService;

  public ApWithdrawBridgeController(PaymentWithdrawBridgePort bridgePort) {
    this(bridgePort, (ApPayableService) null);
  }

  @Autowired
  public ApWithdrawBridgeController(
      PaymentWithdrawBridgePort bridgePort,
      ObjectProvider<ApPayableService> apPayableServiceProvider) {
    this(bridgePort, apPayableServiceProvider == null ? null : apPayableServiceProvider.getIfAvailable());
  }

  public ApWithdrawBridgeController(
      PaymentWithdrawBridgePort bridgePort,
      ApPayableService apPayableService) {
    this.bridgePort = Objects.requireNonNull(bridgePort, "bridgePort must not be null");
    this.apPayableService = apPayableService;
  }

  public record CreateWithdrawFromApReq(
      long applicantUserId,
      String sourceType,
      String channel,
      String merchantMode,
      String credentialRef,
      BigDecimal amount,
      String currency,
      String payeeName,
      String payeeAccount,
      String payeeBankName) {}

  @RequirePermission("ap:payout:execute")
  @PostMapping("/{requestId}/create-withdraw")
  public ResponseEntity<ApiEnvelope<PaymentWithdrawBridgePort.CreateWithdrawBridgeRes>> createWithdraw(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("requestId") long requestId,
      @RequestBody CreateWithdrawFromApReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    ApPayableService.ClaimedWithdrawRequest claimed = null;
    try {
      if (apPayableService != null) {
        claimed = apPayableService.claimPaymentRequestForWithdraw(actor.tenantId(), requestId);
      }
      String withdrawNo = "AP-WD-" + requestId;
      PaymentWithdrawBridgePort.CreateWithdrawBridgeRes res = bridgePort.createWithdrawOrder(
          new PaymentWithdrawBridgePort.CreateWithdrawBridgeReq(
              actor.tenantId(),
              req.applicantUserId(),
              withdrawNo,
              req.sourceType() != null && !req.sourceType().isBlank() ? req.sourceType() : "TECHNICIAN_COMMISSION",
              requestId,
              req.channel() != null && !req.channel().isBlank() ? req.channel() : "WECHAT_TRANSFER",
              req.merchantMode() != null && !req.merchantMode().isBlank() ? req.merchantMode() : "TENANT_DIRECT",
              req.credentialRef(),
              req.amount(),
              req.currency() != null && !req.currency().isBlank() ? req.currency() : "CNY",
              req.payeeName(),
              req.payeeAccount(),
              req.payeeBankName()));
      return ResponseEntity.ok(ApiEnvelope.ok(res, tid));
    } catch (BusinessException ex) {
      if (claimed != null && apPayableService != null
          && (ex.error().httpStatus() == 503 || ex.error().httpStatus() == 400)) {
        apPayableService.revertPaymentRequestFromProcessing(
            actor.tenantId(), requestId, claimed.previousStatus(), claimed.versionAfterClaim());
      }
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (IllegalArgumentException ex) {
      if (claimed != null && apPayableService != null) {
        apPayableService.revertPaymentRequestFromProcessing(
            actor.tenantId(), requestId, claimed.previousStatus(), claimed.versionAfterClaim());
      }
      return ResponseEntity.badRequest()
          .body(ApiEnvelope.error("INVALID_ARGUMENT", ex.getMessage(), tid));
    } catch (SQLException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("AP_UNAVAILABLE", "AP database unavailable", tid));
    }
  }
}
