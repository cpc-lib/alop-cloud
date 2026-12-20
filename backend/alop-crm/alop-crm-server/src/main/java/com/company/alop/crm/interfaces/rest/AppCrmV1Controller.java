package com.company.alop.crm.interfaces.rest;

import com.company.alop.crm.infrastructure.persistence.mapper.CrmMapper;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Customer-facing app-portal viewing & quotation endpoints (/api/app/v1/{viewings,quotations}). */
@RestController
@RequestMapping("/api/app/v1")
public class AppCrmV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final SqlSessionFactory sqlSessionFactory;
  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(20);
  private final SnowflakeIdGenerator idGen;

  public AppCrmV1Controller(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS);
  }

  public AppCrmV1Controller(DataSource dataSource, SnowflakeIdGenerator idGen) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(CrmMapper.class),
        List.of("mapper/CrmMapper.xml")), idGen);
  }

  @Autowired
  public AppCrmV1Controller(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator idGen) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGen = Objects.requireNonNull(idGen, "idGen must not be null");
  }

  public record CreateViewingReq(
      Long customerId, Long opportunityId, Instant appointmentTime,
      Long advisorId, String intentionLevel, List<Long> resourceUnitIds) {}

  @PostMapping("/viewings")
  public ResponseEntity<Map<String, Object>> createViewing(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateViewingReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    long tenantId = actor.tenantId();
    long customerId = actor.userId();
    long viewingId = idGen.nextId();
    String viewingNo = "VW-" + viewingId;
    Instant appt = req.appointmentTime() != null ? req.appointmentTime() : Instant.now().plusSeconds(86400);
    long advisorId = req.advisorId() != null ? req.advisorId() : 1L;

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      CrmMapper mapper = session.getMapper(CrmMapper.class);
      try {
        mapper.insertViewing(viewingId, tenantId, viewingNo, customerId, req.opportunityId(),
            LocalDateTime.ofInstant(appt, ZoneOffset.UTC), advisorId, req.intentionLevel());
        if (req.resourceUnitIds() != null) {
          for (Long resId : req.resourceUnitIds()) {
            mapper.insertViewingResource(tenantId, viewingId, resId);
          }
        }
        session.commit();
        return ResponseEntity.ok(Map.of(
            "code", "0", "message", "success", "traceId", tid,
            "data", Map.of("viewingId", viewingId, "viewingNo", viewingNo, "status", "BOOKED", "appointmentTime", appt)));
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App viewing create unavailable", "traceId", tid));
    }
  }

  @GetMapping("/viewings/me")
  public ResponseEntity<Map<String, Object>> listMyViewings(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<Map<String, Object>> items = session.getMapper(CrmMapper.class)
          .listMyViewings(actor.tenantId(), actor.userId()).stream()
          .map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("viewingId", ((Number) col(r, "id")).longValue());
            m.put("viewingNo", col(r, "viewing_no"));
            m.put("customerId", ((Number) col(r, "customer_id")).longValue());
            m.put("appointmentTime", toInstant(col(r, "appointment_time")));
            m.put("advisorId", ((Number) col(r, "advisor_id")).longValue());
            m.put("status", col(r, "status"));
            m.put("intentionLevel", col(r, "intention_level"));
            return m;
          })
          .toList();
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", items));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App viewings list unavailable", "traceId", tid));
    }
  }

  @GetMapping("/quotations/{quotationId}")
  public ResponseEntity<Map<String, Object>> getQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("quotationId") long quotationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(CrmMapper.class)
          .findAppQuotation(actor.tenantId(), quotationId, actor.userId());
      if (r == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "QUOTATION_NOT_FOUND", "message", "Quotation not found", "traceId", tid));
      }
      Map<String, Object> data = new LinkedHashMap<>();
      data.put("quotationId", ((Number) col(r, "id")).longValue());
      data.put("quotationNo", col(r, "quotation_no"));
      data.put("customerId", ((Number) col(r, "customer_id")).longValue());
      data.put("opportunityId", col(r, "opportunity_id"));
      data.put("currentVersionNo", ((Number) col(r, "current_version_no")).intValue());
      data.put("quotationVersionId", col(r, "version_id"));
      data.put("status", col(r, "status"));
      data.put("currency", col(r, "currency"));
      data.put("totalAmount", col(r, "total_amount"));
      data.put("depositAmount", col(r, "deposit_amount"));
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App quotation query unavailable", "traceId", tid));
    }
  }

  private static Instant toInstant(Object val) {
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    throw new IllegalStateException("Unexpected temporal value: " + val);
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
