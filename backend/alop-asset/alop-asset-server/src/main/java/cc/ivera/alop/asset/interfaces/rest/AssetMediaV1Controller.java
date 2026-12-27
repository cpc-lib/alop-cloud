package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.application.service.AssetMediaService;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin CRUD/reorder/publish endpoints for {@code resource_media} and {@code listing_media},
 * plus an exact-path public read endpoint for C-end multi-photo gallery carousels.
 */
@RestController
@DataScope(resourceType = "ASSET")
public class AssetMediaV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final AssetMediaService mediaService;
  private final long publicCatalogTenantId;

  public AssetMediaV1Controller(
      AssetMediaService mediaService,
      @Value("${alop.app.public-catalog-tenant-id:0}") long publicCatalogTenantId) {
    this.mediaService = Objects.requireNonNull(mediaService, "mediaService must not be null");
    this.publicCatalogTenantId = publicCatalogTenantId;
  }

  public record MediaListResponse(List<AssetMediaService.MediaItemView> items) {}
  public record ReorderReq(List<AssetMediaService.ReorderMediaItem> items) {}

  @RequirePermission("asset:view")
  @GetMapping("/api/admin/v1/resources/{resourceUnitId}/media")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> listAdminResourceMedia(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ok(traceId, new MediaListResponse(mediaService.listResourceMedia(actor.tenantId(), resourceUnitId)));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/api/admin/v1/resources/{resourceUnitId}/media")
  public ResponseEntity<ApiEnvelope<AssetMediaService.MediaItemView>> addResourceMedia(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @RequestBody AssetMediaService.AddResourceMediaCmd cmd,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    try {
      return ok(traceId, mediaService.addResourceMedia(actor.tenantId(), resourceUnitId, cmd));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().body(ApiEnvelope.error("INVALID_REQUEST", ex.getMessage(), tid(traceId)));
    }
  }

  @RequirePermission("asset:edit")
  @PostMapping("/api/admin/v1/resources/{resourceUnitId}/media/{mediaId}/cover")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> setCover(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @PathVariable("mediaId") long mediaId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ok(traceId, new MediaListResponse(mediaService.setCover(actor.tenantId(), resourceUnitId, mediaId)));
  }

  @RequirePermission("asset:edit")
  @PutMapping("/api/admin/v1/resources/{resourceUnitId}/media/reorder")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> reorder(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @RequestBody ReorderReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ok(traceId, new MediaListResponse(
        mediaService.reorder(actor.tenantId(), resourceUnitId, req == null ? List.of() : req.items())));
  }

  @RequirePermission("asset:edit")
  @DeleteMapping("/api/admin/v1/resources/{resourceUnitId}/media/{mediaId}")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> deleteMedia(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @PathVariable("mediaId") long mediaId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ok(traceId, new MediaListResponse(mediaService.softDelete(actor.tenantId(), resourceUnitId, mediaId)));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/api/admin/v1/resources/{resourceUnitId}/media/publish-listing")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> publishToListing(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @RequestBody(required = false) AssetMediaService.PublishListingMediaCmd cmd,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ok(traceId, new MediaListResponse(mediaService.publishToListing(actor.tenantId(), resourceUnitId, cmd)));
  }

  @RequirePermission("asset:view")
  @GetMapping("/api/admin/v1/listings/{resourceUnitId}/media")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> listAdminListingMedia(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceUnitId") long resourceUnitId,
      @RequestParam(value = "channel", defaultValue = "MINIAPP") String channel,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return ok(traceId, new MediaListResponse(mediaService.listListingMedia(actor.tenantId(), resourceUnitId, channel)));
  }

  @GetMapping("/api/app/v1/public/resources/media")
  public ResponseEntity<ApiEnvelope<MediaListResponse>> listPublicResourceMedia(
      @RequestParam("id") long resourceUnitId,
      @RequestParam(value = "channel", defaultValue = "MINIAPP") String channel,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String t = tid(traceId);
    if (publicCatalogTenantId <= 0) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("PUBLIC_CATALOG_NOT_CONFIGURED", "Public resource catalog is not configured", t));
    }
    return ResponseEntity.ok(ApiEnvelope.ok(
        new MediaListResponse(mediaService.listListingMedia(publicCatalogTenantId, resourceUnitId, channel)), t));
  }

  private static String tid(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static <T> ResponseEntity<ApiEnvelope<T>> ok(String traceId, T data) {
    return ResponseEntity.ok(ApiEnvelope.ok(data, tid(traceId)));
  }
}
