package com.company.alop.asset.interfaces.rest;

import com.company.alop.framework.common.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal resource browsing endpoints (/api/app/v1/resources/**). */
@RestController
@RequestMapping("/api/app/v1/resources")
public class AppResourceV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final DataSource dataSource;

  public AppResourceV1Controller(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
  }

  @GetMapping
  public ResponseEntity<Map<String, Object>> listResources(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @RequestParam(value = "resourceType", required = false) String resourceType,
      @RequestParam(value = "areaMin", required = false) BigDecimal areaMin,
      @RequestParam(value = "areaMax", required = false) BigDecimal areaMax,
      @RequestParam(value = "keyword", required = false) String keyword,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    int safePage = Math.max(1, pageNo);
    int safeSize = Math.min(100, Math.max(1, pageSize));
    int offset = (safePage - 1) * safeSize;

    StringBuilder sql = new StringBuilder(
        "SELECT r.id, r.asset_id, r.space_id, r.resource_code, r.resource_name, r.resource_type, "
            + "r.area, r.capacity, r.physical_status, r.sale_status "
            + "FROM resource_unit r WHERE r.tenant_id = ? AND r.deleted = 0 AND r.rentable = 1");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (resourceType != null && !resourceType.isBlank()) {
      sql.append(" AND r.resource_type = ?");
      params.add(resourceType.trim());
    }
    if (areaMin != null) {
      sql.append(" AND r.area >= ?");
      params.add(areaMin);
    }
    if (areaMax != null) {
      sql.append(" AND r.area <= ?");
      params.add(areaMax);
    }
    if (keyword != null && !keyword.isBlank()) {
      sql.append(" AND (r.resource_name LIKE ? OR r.resource_code LIKE ?)");
      String pat = "%" + keyword.trim() + "%";
      params.add(pat);
      params.add(pat);
    }
    sql.append(" ORDER BY r.id DESC LIMIT ? OFFSET ?");

    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      int idx = 1;
      for (Object p : params) ps.setObject(idx++, p);
      ps.setInt(idx++, safeSize);
      ps.setInt(idx, offset);
      List<Map<String, Object>> items = new ArrayList<>();
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> item = new LinkedHashMap<>();
          item.put("resourceUnitId", rs.getLong("id"));
          item.put("assetId", rs.getLong("asset_id"));
          item.put("spaceId", rs.getObject("space_id"));
          item.put("resourceCode", rs.getString("resource_code"));
          item.put("resourceName", rs.getString("resource_name"));
          item.put("resourceType", rs.getString("resource_type"));
          item.put("area", rs.getBigDecimal("area"));
          item.put("capacity", rs.getObject("capacity"));
          item.put("physicalStatus", rs.getString("physical_status"));
          item.put("saleStatus", rs.getString("sale_status"));
          items.add(item);
        }
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_UNAVAILABLE", "message", "App resource query unavailable", "traceId", tid));
    }
  }

  @GetMapping("/{resourceId}")
  public ResponseEntity<Map<String, Object>> getResource(
      @RequestAttribute(value = TENANT_CONTEXT_ATTR, required = false) TenantContext actor,
      @RequestHeader(value = "X-Tenant-Id", required = false) Long headerTenantId,
      @PathVariable("resourceId") long resourceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor != null ? actor.tenantId() : (headerTenantId != null ? headerTenantId : 0L);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, asset_id, space_id, resource_code, resource_name, resource_type, "
                 + "area, capacity, rentable, sellable, physical_status, sale_status "
                 + "FROM resource_unit WHERE tenant_id = ? AND id = ? AND deleted = 0")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, resourceId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return ResponseEntity.status(HttpStatus.NOT_FOUND)
              .body(Map.of("code", "RESOURCE_NOT_FOUND", "message", "Resource not found", "traceId", tid));
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("resourceUnitId", rs.getLong("id"));
        detail.put("assetId", rs.getLong("asset_id"));
        detail.put("spaceId", rs.getObject("space_id"));
        detail.put("resourceCode", rs.getString("resource_code"));
        detail.put("resourceName", rs.getString("resource_name"));
        detail.put("resourceType", rs.getString("resource_type"));
        detail.put("area", rs.getBigDecimal("area"));
        detail.put("capacity", rs.getObject("capacity"));
        detail.put("rentable", rs.getInt("rentable") == 1);
        detail.put("sellable", rs.getInt("sellable") == 1);
        detail.put("physicalStatus", rs.getString("physical_status"));
        detail.put("saleStatus", rs.getString("sale_status"));
        return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", detail));
      }
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_UNAVAILABLE", "message", "App resource detail unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
