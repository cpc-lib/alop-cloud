package cc.ivera.alop.reservation.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.ivera.alop.asset.api.rpc.AssetReservationVerifyRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.reservation.application.service.ReservationService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DubboAssetVerificationClientTest {

  @Test
  void enrichesAuthoritativePriceAndPeersAndPropagatesRejections() {
    Instant t1 = Instant.parse("2026-07-01T00:00:00Z");
    Instant t2 = Instant.parse("2026-08-01T00:00:00Z");
    ReservationService.ReservationItemCmd cmd =
        new ReservationService.ReservationItemCmd(501L, 801L, t1, t2, BigDecimal.ONE, Set.of());

    DubboAssetVerificationClient okClient = new DubboAssetVerificationClient(req ->
        AssetReservationVerifyRpcService.VerifyReservationReply.success(List.of(
            new AssetReservationVerifyRpcService.VerifiedReservationItemDto(
                501L, 801L, new BigDecimal("3500.00"), "CNY", List.of(501L, 502L, 503L)))));
    List<ReservationService.ReservationItemCmd> enriched = okClient.verifyAndEnrich(100L, List.of(cmd));
    assertEquals(1, enriched.size());
    assertEquals(new BigDecimal("3500.00"), enriched.get(0).quotedPrice());
    assertEquals(Set.of(502L, 503L), enriched.get(0).conflictPeerResourceIds());

    DubboAssetVerificationClient rejectClient = new DubboAssetVerificationClient(req ->
        AssetReservationVerifyRpcService.VerifyReservationReply.failure(409, "RESOURCE_RENOVATING", "under renovation"));
    BusinessException rej = assertThrows(BusinessException.class,
        () -> rejectClient.verifyAndEnrich(100L, List.of(cmd)));
    assertEquals("RESOURCE_RENOVATING", rej.error().code());
    assertEquals(409, rej.error().httpStatus());

    DubboAssetVerificationClient downClient = new DubboAssetVerificationClient(req -> {
      throw new RuntimeException("triple broken");
    });
    BusinessException down = assertThrows(BusinessException.class,
        () -> downClient.verifyAndEnrich(100L, List.of(cmd)));
    assertEquals(AssetVerificationClient.ASSET_VERIFICATION_UNAVAILABLE.code(), down.error().code());
  }
}
