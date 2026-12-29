package cc.ivera.alop.agreement.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.reservation.api.rpc.ReservationCommitRpcService;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;

class DubboReservationCommitClientTest {

  @Test
  void preservesUnknownOnSentinelDegradeOrTimeoutAndPropagatesInternalAuthError() {
    AtomicReference<Long> seenTenant = new AtomicReference<>();
    ReservationCommitRpcService stub = new ReservationCommitRpcService() {
      @Override
      public ReservationCommitReply commitReservation(CommitReservationRequest req) {
        seenTenant.set(RpcTenantContext.currentTenantId());
        if (req.reservationId() == 1L) {
          return ReservationCommitReply.success(1L, "RES-1", "COMMITTED");
        }
        if (req.reservationId() == 2L) {
          return ReservationCommitReply.failure(409, "CONFLICT", "conflict");
        }
        if (req.reservationId() == 3L) {
          throw new BusinessException(CommonErrors.SERVICE_DEGRADED);
        }
        if (req.reservationId() == 4L) {
          throw new RpcException(RpcException.TIMEOUT_EXCEPTION, "timeout");
        }
        throw new RpcException(RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
      }

      @Override
      public ReservationCommitReply queryReservationStatus(long tenantId, long reservationId) {
        if (reservationId == 1L) {
          return ReservationCommitReply.success(1L, "RES-1", "COMMITTED");
        }
        if (reservationId == 2L) {
          return ReservationCommitReply.failure(404, "NOT_FOUND", "missing");
        }
        return ReservationCommitReply.success(reservationId, "RES-X", "HELD");
      }

      @Override
      public ReservationCommitReply releaseReservation(ReleaseReservationRequest req) {
        if (req.reservationId() == 1L) {
          return ReservationCommitReply.success(1L, "RES-1", "RELEASED");
        }
        return ReservationCommitReply.failure(503, "RESERVATION_UNAVAILABLE", "down");
      }
    };

    DubboReservationCommitClient client = new DubboReservationCommitClient(stub);
    assertEquals(ReservationCommitPort.Result.COMMITTED, client.commitReservation(100L, 1L, 10L, "req-1"));
    assertEquals(100L, seenTenant.get());
    assertEquals(ReservationCommitPort.Result.FAILED, client.commitReservation(100L, 2L, 10L, "req-2"));
    assertEquals(ReservationCommitPort.Result.UNKNOWN, client.commitReservation(100L, 3L, 10L, "req-3"));
    assertEquals(ReservationCommitPort.Result.UNKNOWN, client.commitReservation(100L, 4L, 10L, "req-4"));
    BusinessException authEx = assertThrows(BusinessException.class,
        () -> client.commitReservation(100L, 5L, 10L, "req-5"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), authEx.error().code());

    assertEquals(ReservationCommitPort.Result.COMMITTED, client.queryCommitStatus(100L, 1L, "req-1"));
    assertEquals(ReservationCommitPort.Result.FAILED, client.queryCommitStatus(100L, 2L, "req-2"));
    assertEquals(ReservationCommitPort.Result.UNKNOWN, client.queryCommitStatus(100L, 9L, "req-9"));

    assertDoesNotThrow(() -> client.releaseCommittedReservation(100L, 1L, "req-1"));
    assertThrows(IllegalStateException.class, () -> client.releaseCommittedReservation(100L, 9L, "req-9"));
  }
}
