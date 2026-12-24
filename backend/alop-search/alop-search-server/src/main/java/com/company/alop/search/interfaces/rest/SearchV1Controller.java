package com.company.alop.search.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.DataScope;
import com.company.alop.framework.datascope.RequirePermission;
import com.company.alop.search.application.service.TenantSearchIndexService;
import com.company.alop.search.infrastructure.integration.SearchListingGateway;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
  public ResponseEntity<Map<String, Object>> search(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "docType", required = false) String docType,
      @RequestParam(value = "q", required = false) String q,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "0");
    body.put("message", "success");
    body.put("traceId", tid);
    body.put("data", service.search(actor.tenantId(), docType, q));
    return ResponseEntity.ok(body);
  }

  @RequirePermission("asset:view")
  @GetMapping("/listings")
  public ResponseEntity<Map<String, Object>> searchListings(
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
    return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", hits));
  }

  @RequirePermission("asset:view")
  @GetMapping("/listings/cities")
  public ResponseEntity<Map<String, Object>> aggregateListingCities(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    List<SearchListingGateway.CityCount> cities = listingGateway == null
        ? List.of()
        : listingGateway.aggregateCities(actor.tenantId());
    return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", cities));
  }

  @RequirePermission("asset:view")
  @GetMapping("/listings/dashboard")
  public ResponseEntity<Map<String, Object>> getListingDashboard(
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
    return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", stats));
  }
}
