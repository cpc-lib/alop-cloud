package cc.ivera.alop.payment.infrastructure.client;

import cc.ivera.alop.finance.api.rpc.FinanceInternalRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.payment.application.saga.FinanceRefundReservationPort;
import cc.ivera.alop.payment.domain.model.Money;
import java.util.Objects;
import org.apache.dubbo.rpc.RpcException;

/**
 * Dubbo 3 Triple adapter to {@code alop-finance} for durable refund reservation lifecycle
 * (reserve / confirm / release) inside {@code alop-payment} {@code RefundReservationSaga}.
 *
 * <p>Surfaces {@link CommonErrors#INTERNAL_AUTH_FAILED} on internal auth rejection and fails
 * closed with {@link IllegalStateException} on transport/Sentinel/dependency errors so the Saga
 * retries or parks safely without ever fabricating a confirmed reservation.
 */
public final class DubboFinanceRefundReservationClient implements FinanceRefundReservationPort {

  private final FinanceInternalRpcService rpcService;

  public DubboFinanceRefundReservationClient(FinanceInternalRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public String reserveRefundAmount(
      long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
    Objects.requireNonNull(refundAmount, "refundAmount must not be null");
    try {
      FinanceInternalRpcService.RefundReservationReply reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.reserveRefundAmount(
              new FinanceInternalRpcService.RefundReservationRequest(
                  tenantId, paymentOrderId, refundAmount.amount(), refundAmount.currency(),
                  refundRequestId)));
      requireSuccess(reply, "reserveRefundAmount");
      return reply.reservationNo() == null || reply.reservationNo().isBlank()
          ? refundRequestId : reply.reservationNo().trim();
    } catch (BusinessException ex) {
      throw ex;
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new IllegalStateException("Finance refund reservation RPC failed: " + ex.getMessage(), ex);
    }
  }

  @Override
  public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {
    try {
      FinanceInternalRpcService.RefundReservationReply reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.confirmRefundReservation(
              new FinanceInternalRpcService.ConfirmRefundReservationRequest(
                  tenantId, reservationId, refundNo, null)));
      requireSuccess(reply, "confirmRefundReservation");
    } catch (BusinessException ex) {
      throw ex;
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new IllegalStateException("Finance refund confirm RPC failed: " + ex.getMessage(), ex);
    }
  }

  @Override
  public void releaseRefundReservation(long tenantId, String reservationId, String reason) {
    try {
      FinanceInternalRpcService.RefundReservationReply reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.releaseRefundReservation(
              new FinanceInternalRpcService.ReleaseRefundReservationRequest(
                  tenantId, reservationId, reason)));
      requireSuccess(reply, "releaseRefundReservation");
    } catch (BusinessException ex) {
      throw ex;
    } catch (RpcException ex) {
      if (isAuthForbidden(ex)) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new IllegalStateException("Finance refund release RPC failed: " + ex.getMessage(), ex);
    }
  }

  private static void requireSuccess(
      FinanceInternalRpcService.RefundReservationReply reply, String op) {
    if (reply == null) {
      throw new IllegalStateException("Finance " + op + " returned null reply");
    }
    if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
      throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
    }
    if (!reply.ok()) {
      throw new IllegalStateException(
          "Finance " + op + " failed with HTTP " + reply.httpStatus() + ": " + reply.errorCode());
    }
  }

  private static boolean isAuthForbidden(RpcException ex) {
    return ex.getCode() == RpcException.FORBIDDEN_EXCEPTION
        || (ex.getMessage() != null && ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED"));
  }
}
