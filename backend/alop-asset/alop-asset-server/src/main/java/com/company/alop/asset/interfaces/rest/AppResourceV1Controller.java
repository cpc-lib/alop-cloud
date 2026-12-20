package com.company.alop.asset.interfaces.rest;

import com.company.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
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

  private final SqlSessionFactory sqlSessionFactory;

  public AppResourceV1Controller(DataSource dataSource) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(AssetMapper.class),
        List.of("mapper/AssetMapper.xml")));
  }

  @Autowired
  public AppResourceV1Controller(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @GetMapping
  public ResponseEntity<Map<String, Object>> listResources(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestParam(value = "resourceType", required = false) String resourceType,
      @RequestParam(value = "areaMin", required = false) BigDecimal areaMin,
      @RequestParam(value = "areaMax", required = false) BigDecimal areaMax,
      @RequestParam(value = "keyword", required = false) String keyword,
      @RequestParam(value = "pageNo", defaultValue = "1") int pageNo,
      @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    int safePage = Math.max(1, pageNo);
    int safeSize = Math.min(100, Math.max(1, pageSize));
    int offset = (safePage - 1) * safeSize;
    String normType = (resourceType != null && !resourceType.isBlank()) ? resourceType.trim() : null;
    String keywordPattern = (keyword != null && !keyword.isBlank()) ? "%" + keyword.trim() + "%" : null;

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> rows = session.getMapper(AssetMapper.class)
          .listAppResources(tenantId, normType, areaMin, areaMax, keywordPattern, safeSize, offset);
      List<Map<String, Object>> items = new ArrayList<>(rows.size());
      for (Map<String, Object> r : rows) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("resourceUnitId", toLong(col(r, "id")));
        item.put("assetId", toLong(col(r, "asset_id")));
        item.put("spaceId", col(r, "space_id"));
        item.put("resourceCode", toStr(col(r, "resource_code")));
        item.put("resourceName", toStr(col(r, "resource_name")));
        item.put("resourceType", toStr(col(r, "resource_type")));
        item.put("area", toDecimal(col(r, "area")));
        item.put("capacity", col(r, "capacity"));
        item.put("physicalStatus", toStr(col(r, "physical_status")));
        item.put("saleStatus", toStr(col(r, "sale_status")));
        items.add(item);
      }
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_UNAVAILABLE", "message", "App resource query unavailable", "traceId", tid));
    }
  }

  @GetMapping("/{resourceId}")
  public ResponseEntity<Map<String, Object>> getResource(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("resourceId") long resourceId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(AssetMapper.class).findAppResourceUnit(tenantId, resourceId);
      if (r == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "RESOURCE_NOT_FOUND", "message", "Resource not found", "traceId", tid));
      }
      Map<String, Object> detail = new LinkedHashMap<>();
      detail.put("resourceUnitId", toLong(col(r, "id")));
      detail.put("assetId", toLong(col(r, "asset_id")));
      detail.put("spaceId", col(r, "space_id"));
      detail.put("resourceCode", toStr(col(r, "resource_code")));
      detail.put("resourceName", toStr(col(r, "resource_name")));
      detail.put("resourceType", toStr(col(r, "resource_type")));
      detail.put("area", toDecimal(col(r, "area")));
      detail.put("capacity", col(r, "capacity"));
      detail.put("rentable", toInt(col(r, "rentable")) == 1);
      detail.put("sellable", toInt(col(r, "sellable")) == 1);
      detail.put("physicalStatus", toStr(col(r, "physical_status")));
      detail.put("saleStatus", toStr(col(r, "sale_status")));
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", detail));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "ASSET_UNAVAILABLE", "message", "App resource detail unavailable", "traceId", tid));
    }
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  private static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    if (val instanceof Boolean b) return b ? 1 : 0;
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }
}
