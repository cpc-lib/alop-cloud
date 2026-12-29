package cc.ivera.alop.ap.infrastructure.integration;

import cc.ivera.alop.ap.application.service.PaymentWithdrawBridgePort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.api.rpc.PaymentInternalRpcService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple adapter calling {@code alop-payment}
 * {@link PaymentInternalRpcService#createWithdrawOrder} from {@code alop-ap}.
 */
public class DubboPaymentWithdrawBridgeAdapter implements PaymentWithdrawBridgePort {

  private static final Logger log = LoggerFactory.getLogger(DubboPaymentWithdrawBridgeAdapter.class);

  private static final ErrorDefinition BRIDGE_UNAVAILABLE =
      new ErrorDefinition("PAYMENT_WITHDRAW_BRIDGE_UNAVAILABLE", 503, true,
          "Failed to create withdraw_order in alop-payment over RPC");

  private final PaymentInternalRpcService rpcService;

  public DubboPaymentWithdrawBridgeAdapter(PaymentInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public CreateWithdrawBridgeRes createWithdrawOrder(CreateWithdrawBridgeReq req) {
    try {
      PaymentInternalRpcService.CreateWithdrawOrderReply reply = RpcTenantContext.withTenant(
          req.tenantId(),
          () -> rpcService.createWithdrawOrder(new PaymentInternalRpcService.CreateWithdrawOrderRequest(
              req.tenantId(),
              req.applicantUserId(),
              req.withdrawNo(),
              req.sourceType(),
              req.sourceId(),
              req.channel(),
              req.merchantMode(),
              req.credentialRef(),
              req.amount(),
              req.currency(),
              req.payeeName(),
              req.payeeAccount(),
              req.payeeBankName(),
              null)));
      if (reply == null || !reply.ok()) {
        throw new BusinessException(BRIDGE_UNAVAILABLE);
      }
      return new CreateWithdrawBridgeRes(req.withdrawNo(), "SUBMITTED_TO_PAYMENT", reply.providerBillNo());
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo AP withdraw bridge failed for {}: {}", req.withdrawNo(), ex.getMessage());
      throw new BusinessException(BRIDGE_UNAVAILABLE);
    }
  }
}
