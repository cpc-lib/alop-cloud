package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Frozen V1 Asset & Resource REST endpoints aligned with spec/alop-v7.0/04-openapi/asset.yaml.
 */
@RestController
@RequestMapping("/api/admin/v1")
@DataScope(resourceType = "ASSET")
public class AssetV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AssetHierarchyService service;

  public AssetV1Controller(AssetHierarchyService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateAssetReq(String assetCode, String assetName, String assetType,
                               String ownershipType, String operationMode, Long managementTeamId) {}
  public record CreateResourceReq(long assetId, Long spaceId, String resourceCode, String resourceName,
                                  String resourceType, BigDecimal area, Integer capacity,
                                  boolean rentable, boolean sellable,
                                  String cityCode, String cityName,
                                  BigDecimal monthlyRent, String orientation, Integer distanceMeters,
                                  String nearbyLandmark, String districtName,
                                  BigDecimal longitude, BigDecimal latitude, String highlights) {}
  public record UpdateListingProfileReq(String cityCode, String cityName,
                                        BigDecimal monthlyRent, String orientation, Integer distanceMeters,
                                        String nearbyLandmark, String districtName,
                                        BigDecimal longitude, BigDecimal latitude, String highlights) {}
  public record CreateSpaceReq(Long parentSpaceId, String spaceCode, String spaceName, String spaceType) {}
  public record CreateConflictGroupReq(String groupCode, String groupType, String name) {}
  public record ScheduleRenovationReq(String renovationNo, long resourceUnitId, Instant startTime, Instant endTime, String reason) {}

  public record AssetSubmittedResponse(long assetId, String status) {}
  public record ConflictGroupCreatedResponse(long groupId) {}
  public record RenovationScheduledResponse(long renovationId) {}

  @RequirePermission("asset:edit")
  @PostMapping("/assets")
  public ResponseEntity<ApiEnvelope<JdbcAssetRepository.AssetRecord>> createAsset(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateAssetReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createAsset(
        actor.tenantId(), actor.userId(), req.assetCode(), req.assetName(),
        req.assetType(), req.ownershipType(), req.operationMode(), req.managementTeamId()));
  }

  @RequirePermission("asset:approve")
  @PostMapping("/assets/{assetId}/submit")
  public ResponseEntity<ApiEnvelope<AssetSubmittedResponse>> submitAsset(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestParam(value = "version", defaultValue = "0") int version,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.submitAsset(actor.tenantId(), assetId, version, actor.userId());
      return new AssetSubmittedResponse(assetId, "ACTIVE");
    });
  }

  @RequirePermission("asset:edit")
  @PostMapping("/resources")
  public ResponseEntity<ApiEnvelope<JdbcAssetRepository.ResourceUnitRecord>> createResource(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateResourceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    AssetHierarchyService.ListingProfileCmd profile = new AssetHierarchyService.ListingProfileCmd(
        req.cityCode(), req.cityName(),
        req.monthlyRent(), req.orientation(), req.distanceMeters(),
        req.nearbyLandmark(), req.districtName(),
        req.longitude(), req.latitude(), req.highlights());
    return execute(traceId, () -> service.createResourceUnit(
        actor.tenantId(), req.assetId(), req.spaceId(), req.resourceCode(), req.resourceName(),
        req.resourceType(), req.area(), req.capacity(), req.rentable(), req.sellable(),
        profile.hasAnyValue() ? profile : null));
  }

  @RequirePermission("asset:edit")
  @PutMapping("/resources/{resourceId}/listing-profile")
  public ResponseEntity<ApiEnvelope<JdbcAssetRepository.ListingProfileRecord>> updateListingProfile(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceId") long resourceId,
      @RequestBody UpdateListingProfileReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    AssetHierarchyService.ListingProfileCmd profile = new AssetHierarchyService.ListingProfileCmd(
        req.cityCode(), req.cityName(),
        req.monthlyRent(), req.orientation(), req.distanceMeters(),
        req.nearbyLandmark(), req.districtName(),
        req.longitude(), req.latitude(), req.highlights());
    return execute(traceId, () -> service.upsertListingProfile(actor.tenantId(), resourceId, profile));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/resources/{resourceId}/offline")
  public ResponseEntity<ApiEnvelope<JdbcAssetRepository.ListingProfileRecord>> offlineListing(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceId") long resourceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.offlineListing(actor.tenantId(), resourceId));
  }

  @RequirePermission("asset:view")
  @GetMapping("/resources/{resourceId}/availability")
  public ResponseEntity<ApiEnvelope<AssetHierarchyService.AvailabilityResult>> checkAvailability(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceId") long resourceId,
      @RequestParam(value = "startTime", required = false) Instant startTime,
      @RequestParam(value = "endTime", required = false) Instant endTime,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Instant from = startTime != null ? startTime : Instant.now();
    Instant to = endTime != null ? endTime : from.plusSeconds(86400);
    return execute(traceId, () -> service.checkAvailability(actor.tenantId(), resourceId, from, to));
  }

  @RequirePermission("parking:view")
  @GetMapping("/parking-spaces/{resourceId}/availability")
  public ResponseEntity<ApiEnvelope<AssetHierarchyService.AvailabilityResult>> checkParkingSpaceAvailability(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceId") long resourceId,
      @RequestParam(value = "startTime", required = false) Instant startTime,
      @RequestParam(value = "endTime", required = false) Instant endTime,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    Instant from = startTime != null ? startTime : Instant.now();
    Instant to = endTime != null ? endTime : from.plusSeconds(86400);
    return execute(traceId, () -> service.checkAvailability(actor.tenantId(), resourceId, from, to));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/assets/{assetId}/spaces")
  public ResponseEntity<ApiEnvelope<JdbcAssetRepository.SpaceRecord>> createSpace(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("assetId") long assetId,
      @RequestBody CreateSpaceReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> service.createSpace(
        actor.tenantId(), assetId, req.parentSpaceId(), req.spaceCode(), req.spaceName(), req.spaceType()));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/conflict-groups")
  public ResponseEntity<ApiEnvelope<ConflictGroupCreatedResponse>> createConflictGroup(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateConflictGroupReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new ConflictGroupCreatedResponse(
        service.createConflictGroup(actor.tenantId(), req.groupCode(), req.groupType(), req.name())));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/renovations")
  public ResponseEntity<ApiEnvelope<RenovationScheduledResponse>> scheduleRenovation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody ScheduleRenovationReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new RenovationScheduledResponse(
        service.scheduleRenovation(actor.tenantId(), req.renovationNo(), req.resourceUnitId(),
            req.startTime(), req.endTime(), req.reason())));
  }

  @FunctionalInterface
  private interface SqlAction<T> {
    T run() throws SQLException;
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("ASSET_UNAVAILABLE", "Asset dependency unavailable", tid));
    }
  }
}
