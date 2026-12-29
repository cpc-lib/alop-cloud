package cc.ivera.alop.asset.interfaces.rpc;

import cc.ivera.alop.asset.api.rpc.AssetReservationVerifyRpcService;
import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * Dubbo 3 Triple provider exposing {@link AssetReservationVerifyRpcService} over {@code alop-asset}.
 */
@DubboService(version = "1.0.0", group = "alop")
public class AssetReservationVerifyRpcServiceImpl implements AssetReservationVerifyRpcService {

  private final AssetHierarchyService hierarchyService;

  public AssetReservationVerifyRpcServiceImpl(AssetHierarchyService hierarchyService) {
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
  }

  @Override
  public VerifyReservationReply verifyReservationItems(VerifyReservationRequest req) {
    if (req == null || req.tenantId() <= 0 || req.items() == null || req.items().isEmpty()) {
      return VerifyReservationReply.failure(400, "INVALID_REQUEST", "tenantId and non-empty items are required");
    }
    try {
      List<AssetHierarchyService.ReservationVerifyItemCmd> cmds = req.items().stream()
          .map(item -> new AssetHierarchyService.ReservationVerifyItemCmd(
              item.resourceUnitId(),
              item.offeringId(),
              Instant.parse(item.startTimeIso()),
              Instant.parse(item.endTimeIso())))
          .toList();
      List<AssetHierarchyService.VerifiedReservationItem> verified =
          hierarchyService.verifyReservationItems(req.tenantId(), cmds);
      List<VerifiedReservationItemDto> dtos = verified.stream()
          .map(v -> new VerifiedReservationItemDto(
              v.resourceUnitId(),
              v.offeringId(),
              v.authoritativePrice(),
              v.currency(),
              v.conflictPeerResourceIds() == null ? List.of() : List.copyOf(v.conflictPeerResourceIds())))
          .toList();
      return VerifyReservationReply.success(dtos);
    } catch (BusinessException ex) {
      return VerifyReservationReply.failure(ex.error().httpStatus(), ex.error().code(), ex.getMessage());
    } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
      return VerifyReservationReply.failure(400, "INVALID_REQUEST", ex.getMessage());
    } catch (SQLException | RuntimeException ex) {
      return VerifyReservationReply.failure(503, "ASSET_UNAVAILABLE", "Asset verification unavailable");
    }
  }
}
