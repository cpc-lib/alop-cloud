package cc.ivera.alop.crm.interfaces.rest;

import cc.ivera.alop.crm.infrastructure.persistence.entity.AppQuotationRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.mapper.CrmMapper;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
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
            m.put("viewingId", r.getId());
            m.put("viewingNo", r.getViewingNo());
            m.put("customerId", r.getCustomerId());
            m.put("appointmentTime", toInstant(r.getAppointmentTime()));
            m.put("advisorId", r.getAdvisorId());
            m.put("status", r.getStatus());
            m.put("intentionLevel", r.getIntentionLevel());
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
      AppQuotationRowEntity r = session.getMapper(CrmMapper.class)
          .findAppQuotation(actor.tenantId(), quotationId, actor.userId());
      if (r == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("code", "QUOTATION_NOT_FOUND", "message", "Quotation not found", "traceId", tid));
      }
      Map<String, Object> data = new LinkedHashMap<>();
      data.put("quotationId", r.getId());
      data.put("quotationNo", r.getQuotationNo());
      data.put("customerId", r.getCustomerId());
      data.put("opportunityId", r.getOpportunityId());
      data.put("currentVersionNo", r.getCurrentVersionNo() == null ? 0 : r.getCurrentVersionNo());
      data.put("quotationVersionId", r.getVersionId());
      data.put("status", r.getStatus());
      data.put("currency", r.getCurrency());
      data.put("totalAmount", r.getTotalAmount());
      data.put("depositAmount", r.getDepositAmount());
      return ResponseEntity.ok(Map.of("code", "0", "message", "success", "traceId", tid, "data", data));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "CRM_UNAVAILABLE", "message", "App quotation query unavailable", "traceId", tid));
    }
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
