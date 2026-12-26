package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal service-to-service endpoint for authoritative reservation validation
 * (resource status, conflict-group peers, renovation overlap, and offering price).
 * Protected fail-closed by constant-time {@code X-Internal-Token} verification.
 */
@RestController
@RequestMapping("/internal/asset/v1")
public class AssetInternalController {

  public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final AssetHierarchyService hierarchyService;
  private final String internalAuthToken;

  @Autowired
  public AssetInternalController(
      AssetHierarchyService hierarchyService,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
    this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
  }

  public record VerifyReservationRequest(
      long tenantId, List<AssetHierarchyService.ReservationVerifyItemCmd> items) {}

  public record VerifySaleRequest(long tenantId, List<Long> resourceUnitIds) {}

  public record VerifyItemsResponse<T>(List<T> items, String code, String message) {
    static <T> VerifyItemsResponse<T> ok(List<T> items) {
      return new VerifyItemsResponse<>(items, null, null);
    }

    static <T> VerifyItemsResponse<T> error(String code, String message) {
      return new VerifyItemsResponse<>(null, code, message);
    }
  }

  @PostMapping("/sales/verify")
  public ResponseEntity<VerifyItemsResponse<AssetHierarchyService.SaleVerifyItemView>> verifySaleItems(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) VerifySaleRequest req) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(VerifyItemsResponse.error("INTERNAL_AUTH_NOT_CONFIGURED",
              "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(VerifyItemsResponse.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    if (req == null || req.tenantId() <= 0 || req.resourceUnitIds() == null || req.resourceUnitIds().isEmpty()) {
      return ResponseEntity.badRequest()
          .body(VerifyItemsResponse.error("INVALID_REQUEST", "tenantId and non-empty resourceUnitIds are required"));
    }
    try {
      List<AssetHierarchyService.SaleVerifyItemView> verified =
          hierarchyService.verifySaleItems(req.tenantId(), req.resourceUnitIds());
      return ResponseEntity.ok(VerifyItemsResponse.ok(verified));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(VerifyItemsResponse.error(ex.error().code(), ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(VerifyItemsResponse.error("ASSET_UNAVAILABLE", "Asset sale verification unavailable"));
    }
  }

  @PostMapping("/reservations/verify")
  public ResponseEntity<VerifyItemsResponse<AssetHierarchyService.VerifiedReservationItem>> verifyReservationItems(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) VerifyReservationRequest req) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(VerifyItemsResponse.error("INTERNAL_AUTH_NOT_CONFIGURED",
              "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(VerifyItemsResponse.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    if (req == null || req.tenantId() <= 0 || req.items() == null || req.items().isEmpty()) {
      return ResponseEntity.badRequest()
          .body(VerifyItemsResponse.error("INVALID_REQUEST", "tenantId and non-empty items are required"));
    }
    try {
      List<AssetHierarchyService.VerifiedReservationItem> verified =
          hierarchyService.verifyReservationItems(req.tenantId(), req.items());
      return ResponseEntity.ok(VerifyItemsResponse.ok(verified));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(VerifyItemsResponse.error(ex.error().code(), ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(VerifyItemsResponse.error("ASSET_UNAVAILABLE", "Asset verification unavailable"));
    }
  }
}
