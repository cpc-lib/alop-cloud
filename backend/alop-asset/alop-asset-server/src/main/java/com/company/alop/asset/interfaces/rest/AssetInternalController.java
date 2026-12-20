package com.company.alop.asset.interfaces.rest;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.framework.common.error.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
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

  @PostMapping("/sales/verify")
  public ResponseEntity<Map<String, Object>> verifySaleItems(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) VerifySaleRequest req) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED",
              "message", "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    if (req == null || req.tenantId() <= 0 || req.resourceUnitIds() == null || req.resourceUnitIds().isEmpty()) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "tenantId and non-empty resourceUnitIds are required"));
    }
    try {
      List<AssetHierarchyService.SaleVerifyItemView> verified =
          hierarchyService.verifySaleItems(req.tenantId(), req.resourceUnitIds());
      return ResponseEntity.ok(Map.of("items", verified));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_UNAVAILABLE", "message", "Asset sale verification unavailable"));
    }
  }

  @PostMapping("/reservations/verify")
  public ResponseEntity<Map<String, Object>> verifyReservationItems(
      @RequestHeader(value = INTERNAL_TOKEN_HEADER, required = false) String token,
      @RequestBody(required = false) VerifyReservationRequest req) {
    if (internalAuthToken.isEmpty()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED",
              "message", "Internal auth token is not configured"));
    }
    if (token == null || !MessageDigest.isEqual(
        internalAuthToken.getBytes(StandardCharsets.UTF_8),
        token.trim().getBytes(StandardCharsets.UTF_8))) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    if (req == null || req.tenantId() <= 0 || req.items() == null || req.items().isEmpty()) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_REQUEST", "message", "tenantId and non-empty items are required"));
    }
    try {
      List<AssetHierarchyService.VerifiedReservationItem> verified =
          hierarchyService.verifyReservationItems(req.tenantId(), req.items());
      return ResponseEntity.ok(Map.of("items", verified));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(Map.of("code", ex.error().code(), "message", ex.getMessage()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_UNAVAILABLE", "message", "Asset verification unavailable"));
    }
  }
}
