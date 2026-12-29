package cc.ivera.alop.agreement.infrastructure.client;

import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.reservation.api.rpc.ReservationCommitRpcService;
import java.util.Objects;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dubbo 3 Triple adapter to {@code alop-reservation} for Agreement Sign Saga commit/query/release.
 *
 * <p>Preserves ALOP Saga safety invariants: transport/timeout/Sentinel-degrade outcomes map
 * strictly to {@link Result#UNKNOWN} so callers never blindly retry an ambiguous reservation commit,
 * while internal auth rejections surface {@link CommonErrors#INTERNAL_AUTH_FAILED}.
 */
public class DubboReservationCommitClient implements ReservationCommitPort {

  private static final Logger log = LoggerFactory.getLogger(DubboReservationCommitClient.class);

  private final ReservationCommitRpcService rpcService;

  public DubboReservationCommitClient(ReservationCommitRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public Result commitReservation(long tenantId, long reservationId, long agreementId, String requestId) {
    try {
      ReservationCommitRpcService.ReservationCommitReply reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.commitReservation(new ReservationCommitRpcService.CommitReservationRequest(
              tenantId, reservationId, agreementId, requestId, 0)));
      if (reply == null) {
        return Result.UNKNOWN;
      }
      if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (reply.ok()) {
        return Result.COMMITTED;
      }
      if (reply.httpStatus() >= 500 || reply.httpStatus() == 408 || reply.httpStatus() == 429) {
        return Result.UNKNOWN;
      }
      return Result.FAILED;
    } catch (BusinessException ex) {
      if (CommonErrors.INTERNAL_AUTH_FAILED.code().equals(ex.error().code())) {
        throw ex;
      }
      log.warn("Dubbo reservation commit degraded for tenant={} resv={}: {}",
          tenantId, reservationId, ex.error().code());
      return Result.UNKNOWN;
    } catch (RpcException ex) {
      if (ex.getCode() == RpcException.FORBIDDEN_EXCEPTION
          || (ex.getMessage() != null && ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED"))) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      log.warn("Dubbo reservation commit RPC error for tenant={} resv={}: {}",
          tenantId, reservationId, ex.getMessage());
      return Result.UNKNOWN;
    } catch (RuntimeException ex) {
      log.warn("Dubbo reservation commit unexpected error for tenant={} resv={}: {}",
          tenantId, reservationId, ex.getMessage());
      return Result.UNKNOWN;
    }
  }

  @Override
  public Result queryCommitStatus(long tenantId, long reservationId, String requestId) {
    try {
      ReservationCommitRpcService.ReservationCommitReply reply = RpcTenantContext.withTenant(
          tenantId, () -> rpcService.queryReservationStatus(tenantId, reservationId));
      if (reply == null) {
        return Result.UNKNOWN;
      }
      if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (reply.ok()) {
        String st = reply.status() == null ? "" : reply.status().trim();
        if ("COMMITTED".equalsIgnoreCase(st) || "CONFIRMED".equalsIgnoreCase(st)) {
          return Result.COMMITTED;
        }
        if ("FAILED".equalsIgnoreCase(st)
            || "CANCELLED".equalsIgnoreCase(st)
            || "EXPIRED".equalsIgnoreCase(st)
            || "RELEASED".equalsIgnoreCase(st)) {
          return Result.FAILED;
        }
        return Result.UNKNOWN;
      }
      if (reply.httpStatus() == 404) {
        return Result.FAILED;
      }
      return Result.UNKNOWN;
    } catch (BusinessException ex) {
      if (CommonErrors.INTERNAL_AUTH_FAILED.code().equals(ex.error().code())) {
        throw ex;
      }
      return Result.UNKNOWN;
    } catch (RpcException ex) {
      if (ex.getCode() == RpcException.FORBIDDEN_EXCEPTION
          || (ex.getMessage() != null && ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED"))) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      return Result.UNKNOWN;
    } catch (RuntimeException ex) {
      return Result.UNKNOWN;
    }
  }

  @Override
  public void releaseCommittedReservation(long tenantId, long reservationId, String requestId) {
    try {
      ReservationCommitRpcService.ReservationCommitReply reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.releaseReservation(new ReservationCommitRpcService.ReleaseReservationRequest(
              tenantId, reservationId, "AGREEMENT_LOCAL_COMMIT_FAILED", requestId)));
      if (reply == null) {
        throw new IllegalStateException("ReleaseCommittedReservation returned null reply");
      }
      if (reply.httpStatus() == 401 || reply.httpStatus() == 403) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      if (!reply.ok()) {
        throw new IllegalStateException(
            "ReleaseCommittedReservation failed with HTTP " + reply.httpStatus() + ": " + reply.errorCode());
      }
    } catch (BusinessException ex) {
      throw ex;
    } catch (RpcException ex) {
      if (ex.getCode() == RpcException.FORBIDDEN_EXCEPTION
          || (ex.getMessage() != null && ex.getMessage().contains("INTERNAL_TOKEN_REQUIRED"))) {
        throw new BusinessException(CommonErrors.INTERNAL_AUTH_FAILED);
      }
      throw new IllegalStateException("ReleaseCommittedReservation RPC failure", ex);
    }
  }
}
