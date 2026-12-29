package cc.ivera.alop.asset.api.rpc;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Dubbo 3 Triple internal RPC contract exposed by {@code alop-asset} for authoritative
 * reservation validation (offering price, conflict-group peers, resource status, renovation guard).
 */
public interface AssetReservationVerifyRpcService {

  VerifyReservationReply verifyReservationItems(VerifyReservationRequest request);

  record VerifyReservationItemDto(
      long resourceUnitId,
      long offeringId,
      String startTimeIso,
      String endTimeIso) implements Serializable {}

  record VerifyReservationRequest(
      long tenantId,
      List<VerifyReservationItemDto> items) implements Serializable {

    public VerifyReservationRequest {
      items = items == null ? new ArrayList<>() : new ArrayList<>(items);
    }
  }

  record VerifiedReservationItemDto(
      long resourceUnitId,
      long offeringId,
      BigDecimal authoritativePrice,
      String currency,
      List<Long> conflictPeerResourceIds) implements Serializable {

    public VerifiedReservationItemDto {
      conflictPeerResourceIds = conflictPeerResourceIds == null
          ? new ArrayList<>() : new ArrayList<>(conflictPeerResourceIds);
    }
  }

  record VerifyReservationReply(
      boolean ok,
      List<VerifiedReservationItemDto> items,
      int httpStatus,
      String errorCode,
      String errorMessage) implements Serializable {

    public VerifyReservationReply {
      items = items == null ? new ArrayList<>() : new ArrayList<>(items);
    }

    public static VerifyReservationReply success(List<VerifiedReservationItemDto> items) {
      return new VerifyReservationReply(true, items, 200, null, null);
    }

    public static VerifyReservationReply failure(int httpStatus, String code, String message) {
      return new VerifyReservationReply(false, new ArrayList<>(), httpStatus, code, message);
    }
  }
}
