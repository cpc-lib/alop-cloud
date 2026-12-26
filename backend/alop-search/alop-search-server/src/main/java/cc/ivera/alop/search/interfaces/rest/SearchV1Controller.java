package cc.ivera.alop.search.interfaces.rest;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.search.application.service.TenantSearchIndexService;
import cc.ivera.alop.search.infrastructure.integration.SearchListingGateway;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "SEARCH")
@RequestMapping("/api/admin/v1/search")
public class SearchV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final TenantSearchIndexService service;
  private final SearchListingGateway listingGateway;

  public SearchV1Controller(TenantSearchIndexService service) {
    this(service, null);
  }

  @Autowired
  public SearchV1Controller(TenantSearchIndexService service, SearchListingGateway listingGateway) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.listingGateway = listingGateway;
  }

  @RequirePermission("asset:view")
  @GetMapping
  public ResponseEntity<ApiEnvelope<List<TenantSearchIndexService.SearchDocument>>> search(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "docType", required = false) String docType,
      @RequestParam(value = "q", required = false) String q,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    return ResponseEntity.ok(ApiEnvelope.ok(service.search(actor.tenantId(), docType, q), tid));
  }

  @RequirePermission("asset:view")
  @GetMapping("/listings")
  public ResponseEntity<ApiEnvelope<List<SearchListingGateway.ListingSearchHit>>> searchListings(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "cityCode", required = false) String cityCode,
      @RequestParam(value = "resourceType", required = false) String resourceType,
      @RequestParam(value = "priceMin", required = false) BigDecimal priceMin,
      @RequestParam(value = "priceMax", required = false) BigDecimal priceMax,
      @RequestParam(value = "orientation", required = false) String orientation,
      @RequestParam(value = "minDistanceMeters", required = false) Integer minDistanceMeters,
      @RequestParam(value = "maxDistanceMeters", required = false) Integer maxDistanceMeters,
      @RequestParam(value = "userLat", required = false) Double userLat,
      @RequestParam(value = "userLng", required = false) Double userLng,
      @RequestParam(value = "keyword", required = false) String keyword,
      @RequestParam(value = "sortBy", required = false) String sortBy,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    List<String> orientations = (orientation == null || orientation.isBlank())
        ? List.of()
        : Arrays.stream(orientation.split(","))
            .map(String::trim).filter(s -> !s.isEmpty())
            .map(s -> s.toUpperCase(Locale.ROOT)).toList();
    List<SearchListingGateway.ListingSearchHit> hits = listingGateway == null
        ? List.of()
        : listingGateway.searchPublished(new SearchListingGateway.ListingSearchQuery(
            actor.tenantId(), cityCode, resourceType, priceMin, priceMax, orientations,
            minDistanceMeters, maxDistanceMeters, userLat, userLng, keyword, sortBy, pageNo, pageSize));
    return ResponseEntity.ok(ApiEnvelope.ok(hits, tid));
  }

  @RequirePermission("asset:view")
  @GetMapping("/listings/cities")
  public ResponseEntity<ApiEnvelope<List<SearchListingGateway.CityCount>>> aggregateListingCities(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    List<SearchListingGateway.CityCount> cities = listingGateway == null
        ? List.of()
        : listingGateway.aggregateCities(actor.tenantId());
    return ResponseEntity.ok(ApiEnvelope.ok(cities, tid));
  }

  @RequirePermission("asset:view")
  @GetMapping("/listings/dashboard")
  public ResponseEntity<ApiEnvelope<SearchListingGateway.ListingDashboardStats>> getListingDashboard(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "cityCode", required = false) String cityCode,
      @RequestParam(value = "resourceType", required = false) String resourceType,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    SearchListingGateway.ListingDashboardStats stats = listingGateway == null
        ? new SearchListingGateway.ListingDashboardStats(
            new SearchListingGateway.DashboardKpi(0L, 0L, 0.0, 0.0, 0.0, 0),
            List.of(), List.of(), List.of(), List.of(), List.of())
        : listingGateway.aggregateDashboard(actor.tenantId(), cityCode, resourceType);
    return ResponseEntity.ok(ApiEnvelope.ok(stats, tid));
  }
}
