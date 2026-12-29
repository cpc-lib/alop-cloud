package cc.ivera.alop.reservation.infrastructure.client;

import cc.ivera.alop.asset.api.rpc.AssetReservationVerifyRpcService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.reservation.application.service.ReservationService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fail-closed Dubbo 3 Triple client calling {@code alop-asset}
 * {@link AssetReservationVerifyRpcService#verifyReservationItems}.
 */
public class DubboAssetVerificationClient implements AssetVerificationClient {

  private static final Logger log = LoggerFactory.getLogger(DubboAssetVerificationClient.class);

  private final AssetReservationVerifyRpcService rpcService;

  public DubboAssetVerificationClient(AssetReservationVerifyRpcService rpcService) {
    this.rpcService = Objects.requireNonNull(rpcService, "rpcService must not be null");
  }

  @Override
  public List<ReservationService.ReservationItemCmd> verifyAndEnrich(
      long tenantId, List<ReservationService.ReservationItemCmd> items) {
    try {
      List<AssetReservationVerifyRpcService.VerifyReservationItemDto> reqItems = items.stream()
          .map(i -> new AssetReservationVerifyRpcService.VerifyReservationItemDto(
              i.resourceUnitId(), i.offeringId(), i.startTime().toString(), i.endTime().toString()))
          .toList();
      AssetReservationVerifyRpcService.VerifyReservationReply reply = RpcTenantContext.withTenant(
          tenantId,
          () -> rpcService.verifyReservationItems(
              new AssetReservationVerifyRpcService.VerifyReservationRequest(tenantId, reqItems)));
      if (reply == null) {
        throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
      }
      if (!reply.ok()) {
        if (reply.httpStatus() >= 400 && reply.httpStatus() < 500) {
          String code = (reply.errorCode() == null || reply.errorCode().isBlank())
              ? "ASSET_REJECTED" : reply.errorCode();
          String msg = (reply.errorMessage() == null || reply.errorMessage().isBlank())
              ? "Asset rejected reservation item" : reply.errorMessage();
          throw new BusinessException(new ErrorDefinition(code, reply.httpStatus(), false, msg));
        }
        throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
      }
      List<AssetReservationVerifyRpcService.VerifiedReservationItemDto> verified = reply.items();
      if (verified == null || verified.size() != items.size()) {
        throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
      }
      List<ReservationService.ReservationItemCmd> enriched = new ArrayList<>(items.size());
      for (int i = 0; i < items.size(); i++) {
        ReservationService.ReservationItemCmd orig = items.get(i);
        AssetReservationVerifyRpcService.VerifiedReservationItemDto v = verified.get(i);
        BigDecimal authPrice = v.authoritativePrice();
        if (authPrice == null || authPrice.compareTo(BigDecimal.ZERO) <= 0) {
          throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
        }
        Set<Long> peers = new LinkedHashSet<>();
        if (v.conflictPeerResourceIds() != null) {
          for (Long pid : v.conflictPeerResourceIds()) {
            if (pid != null && pid > 0 && pid != orig.resourceUnitId()) {
              peers.add(pid);
            }
          }
        }
        enriched.add(new ReservationService.ReservationItemCmd(
            orig.resourceUnitId(), orig.offeringId(), orig.startTime(), orig.endTime(),
            authPrice, Set.copyOf(peers)));
      }
      return List.copyOf(enriched);
    } catch (BusinessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.warn("Dubbo asset verification failed for tenant={}: {}", tenantId, ex.getMessage());
      throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
    }
  }
}
