package cc.ivera.alop.asset.interfaces.rest;

import cc.ivera.alop.asset.infrastructure.persistence.entity.AppResourceCityRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.entity.ResourceUnitRowEntity;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated public rentable resource catalog endpoints for C-end guest browsing.
 *
 * <p>Uses exact paths ({@code /api/app/v1/public/resources} and
 * {@code /api/app/v1/public/resources/detail}) compatible with strict no-wildcard {@code public-paths}
 * policies, never trusts client {@code X-Tenant-Id} headers, and fails closed with HTTP 503 unless
 * {@code alop.app.public-catalog-tenant-id} is explicitly configured on the server.
 */
@RestController
@RequestMapping("/api/app/v1/public/resources")
public class PublicResourceCatalogV1Controller {

  private final SqlSessionFactory sqlSessionFactory;
  private final long publicCatalogTenantId;

  public PublicResourceCatalogV1Controller(DataSource dataSource, long publicCatalogTenantId) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AssetMapper.class),
            List.of("mapper/AssetMapper.xml")),
        publicCatalogTenantId);
  }

  @Autowired
  public PublicResourceCatalogV1Controller(
      SqlSessionFactory sqlSessionFactory,
      @Value("${alop.app.public-catalog-tenant-id:0}") long publicCatalogTenantId) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.publicCatalogTenantId = publicCatalogTenantId;
  }

  @GetMapping
  public ResponseEntity<ApiEnvelope<Object>> listPublicResources(
      @RequestParam(value = "resourceType", required = false) String resourceType,
      @RequestParam(value = "city", required = false) String city,
      @RequestParam(value = "cityCode", required = false) String cityCode,
      @RequestParam(value = "areaMin", required = false) BigDecimal areaMin,
      @RequestParam(value = "areaMax", required = false) BigDecimal areaMax,
      @RequestParam(value = "priceMin", required = false) BigDecimal priceMin,
      @RequestParam(value = "priceMax", required = false) BigDecimal priceMax,
      @RequestParam(value = "orientation", required = false) String orientation,
      @RequestParam(value = "minDistanceMeters", required = false) Integer minDistanceMeters,
      @RequestParam(value = "maxDistanceMeters", required = false) Integer maxDistanceMeters,
      @RequestParam(value = "userLat", required = false) Double userLat,
      @RequestParam(value = "userLng", required = false) Double userLng,
      @RequestParam(value = "locationAddress", required = false) String locationAddress,
      @RequestParam(value = "sortBy", required = false) String sortBy,
      @RequestParam(value = "keyword", required = false) String keyword,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = ResourceCatalogSupport.normalizeTraceId(traceId);
    if (publicCatalogTenantId <= 0) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("PUBLIC_CATALOG_NOT_CONFIGURED",
              "Public resource catalog is not configured", tid));
    }
    int safePage = Math.max(1, pageNo);
    int safeSize = Math.min(100, Math.max(1, pageSize));
    String normType = (resourceType != null && !resourceType.isBlank()) ? resourceType.trim() : null;
    ResourceCatalogSupport.CityFilter cityFilter = ResourceCatalogSupport.parseCityFilter(city, cityCode);
    String keywordPattern = (keyword != null && !keyword.isBlank()) ? "%" + keyword.trim() + "%" : null;
    List<String> orientations = ResourceCatalogSupport.parseOrientations(orientation);
    String normSort = ResourceCatalogSupport.normalizeSort(sortBy);
    boolean useGeo = userLat != null && userLng != null;
    Integer sqlMinDist = useGeo ? null : minDistanceMeters;
    Integer sqlMaxDist = useGeo ? null : maxDistanceMeters;
    int queryLimit = useGeo ? 500 : safeSize;
    int queryOffset = useGeo ? 0 : (safePage - 1) * safeSize;

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<ResourceUnitRowEntity> rows = session.getMapper(AssetMapper.class).listAppResources(
          publicCatalogTenantId, normType, cityFilter.cityCode(), cityFilter.cityName(),
          areaMin, areaMax, priceMin, priceMax,
          orientations, sqlMinDist, sqlMaxDist, keywordPattern, normSort, queryLimit, queryOffset);
      var items = ResourceCatalogSupport.mapAndFilterListings(
          rows, userLat, userLng, locationAddress, minDistanceMeters, maxDistanceMeters, normSort, safePage, safeSize);
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("ASSET_UNAVAILABLE", "Public resource catalog unavailable", tid));
    }
  }

  @GetMapping("/cities")
  public ResponseEntity<ApiEnvelope<Object>> listPublicCities(
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = ResourceCatalogSupport.normalizeTraceId(traceId);
    if (publicCatalogTenantId <= 0) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("PUBLIC_CATALOG_NOT_CONFIGURED",
              "Public resource catalog is not configured", tid));
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<AppResourceCityRowEntity> rows = session.getMapper(AssetMapper.class)
          .listAppResourceCities(publicCatalogTenantId);
      return ResponseEntity.ok(ApiEnvelope.ok(ResourceCatalogSupport.toCityList(rows), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("ASSET_UNAVAILABLE", "Public resource cities unavailable", tid));
    }
  }

  @GetMapping("/detail")
  public ResponseEntity<ApiEnvelope<Object>> getPublicResourceDetail(
      @RequestParam("id") long resourceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = ResourceCatalogSupport.normalizeTraceId(traceId);
    if (publicCatalogTenantId <= 0) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("PUBLIC_CATALOG_NOT_CONFIGURED",
              "Public resource catalog is not configured", tid));
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ResourceUnitRowEntity r = session.getMapper(AssetMapper.class)
          .findAppResourceUnit(publicCatalogTenantId, resourceId);
      if (r == null || !Boolean.TRUE.equals(r.getRentable())) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("RESOURCE_NOT_FOUND", "Resource not found", tid));
      }
      return ResponseEntity.ok(ApiEnvelope.ok(ResourceCatalogSupport.toListingMap(r, true), tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("ASSET_UNAVAILABLE", "Public resource detail unavailable", tid));
    }
  }
}
