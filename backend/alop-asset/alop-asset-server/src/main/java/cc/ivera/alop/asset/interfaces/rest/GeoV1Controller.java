package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.application.service.GeoCodingService;
import cc.ivera.alop.asset.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Strongly-typed REST endpoints for AMap georegeo (geocoding / reverse geocoding).
 * Admin: /api/admin/v1/geo/**
 * App:   /api/app/v1/geo/**
 */
@RestController
public class GeoV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final GeoCodingService geoCodingService;

  public GeoV1Controller(GeoCodingService geoCodingService) {
    this.geoCodingService = Objects.requireNonNull(geoCodingService, "geoCodingService must not be null");
  }

  public record GeocodeRequest(String address, String city) {}

  @RequirePermission("asset:edit")
  @PostMapping("/api/admin/v1/geo/geocode")
  public ResponseEntity<ApiEnvelope<GeoResult>> adminGeocode(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody GeocodeRequest req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    GeoResult res = geoCodingService.geocode(actor.tenantId(), req.address(), req.city());
    return ResponseEntity.ok(ApiEnvelope.ok(res, tid(traceId)));
  }

  @RequirePermission("asset:view")
  @GetMapping("/api/admin/v1/geo/regeo")
  public ResponseEntity<ApiEnvelope<GeoResult>> adminReverseGeocode(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("lat") double lat,
      @RequestParam("lng") double lng,
      @RequestParam(value = "radius", defaultValue = "1000") int radius,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    GeoResult res = geoCodingService.reverseGeocode(actor.tenantId(), lat, lng, radius);
    return ResponseEntity.ok(ApiEnvelope.ok(res, tid(traceId)));
  }

  @RequirePermission("asset:view")
  @GetMapping("/api/admin/v1/geo/usage")
  public ResponseEntity<ApiEnvelope<GeoCodingService.GeoUsageView>> adminUsage(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ResponseEntity.ok(ApiEnvelope.ok(geoCodingService.getUsage(actor.tenantId()), tid(traceId)));
  }

  @GetMapping("/api/app/v1/geo/regeo")
  public ResponseEntity<ApiEnvelope<GeoResult>> appReverseGeocode(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam("lat") double lat,
      @RequestParam("lng") double lng,
      @RequestParam(value = "radius", defaultValue = "1000") int radius,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    GeoResult res = geoCodingService.reverseGeocode(actor.tenantId(), lat, lng, radius);
    return ResponseEntity.ok(ApiEnvelope.ok(res, tid(traceId)));
  }

  private static String tid(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
