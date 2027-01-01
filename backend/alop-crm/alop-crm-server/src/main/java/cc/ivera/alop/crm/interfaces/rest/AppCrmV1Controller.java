package cc.ivera.alop.crm.interfaces.rest;

import cc.ivera.alop.crm.infrastructure.persistence.entity.AppQuotationRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.mapper.CrmMapper;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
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

  public record ViewingCreatedResponse(long viewingId, String viewingNo, String status, Instant appointmentTime) {}
  public record ViewingSummaryItem(
      long viewingId, String viewingNo, long customerId, Instant appointmentTime,
      long advisorId, String status, String intentionLevel) {}
  public record QuotationSummaryResponse(
      long quotationId, String quotationNo, long customerId, Long opportunityId,
      int currentVersionNo, Long quotationVersionId, String status,
      String currency, BigDecimal totalAmount, BigDecimal depositAmount) {}

  @PostMapping("/viewings")
  public ResponseEntity<ApiEnvelope<ViewingCreatedResponse>> createViewing(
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
          List<Long> sortedUniqueResIds = req.resourceUnitIds().stream()
              .filter(resId -> resId != null && resId > 0)
              .distinct()
              .sorted()
              .toList();
          for (Long resId : sortedUniqueResIds) {
            mapper.insertViewingResource(tenantId, viewingId, resId);
          }
        }
        session.commit();
        return ResponseEntity.ok(ApiEnvelope.ok(
            new ViewingCreatedResponse(viewingId, viewingNo, "BOOKED", appt), tid));
      } catch (RuntimeException ex) {
        session.rollback();
        throw ex;
      }
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("CRM_UNAVAILABLE", "App viewing create unavailable", tid));
    }
  }

  @GetMapping("/viewings/me")
  public ResponseEntity<ApiEnvelope<List<ViewingSummaryItem>>> listMyViewings(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<ViewingSummaryItem> items = session.getMapper(CrmMapper.class)
          .listMyViewings(actor.tenantId(), actor.userId()).stream()
          .map(r -> new ViewingSummaryItem(
              r.getId(),
              r.getViewingNo(),
              r.getCustomerId(),
              toInstant(r.getAppointmentTime()),
              r.getAdvisorId(),
              r.getStatus(),
              r.getIntentionLevel()))
          .toList();
      return ResponseEntity.ok(ApiEnvelope.ok(items, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("CRM_UNAVAILABLE", "App viewings list unavailable", tid));
    }
  }

  @GetMapping("/quotations/{quotationId}")
  public ResponseEntity<ApiEnvelope<QuotationSummaryResponse>> getQuotation(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("quotationId") long quotationId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    String tid = normalizeTraceId(traceId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AppQuotationRowEntity r = session.getMapper(CrmMapper.class)
          .findAppQuotation(actor.tenantId(), quotationId, actor.userId());
      if (r == null) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiEnvelope.error("QUOTATION_NOT_FOUND", "Quotation not found", tid));
      }
      QuotationSummaryResponse data = new QuotationSummaryResponse(
          r.getId(),
          r.getQuotationNo(),
          r.getCustomerId(),
          r.getOpportunityId(),
          r.getCurrentVersionNo() == null ? 0 : r.getCurrentVersionNo(),
          r.getVersionId(),
          r.getStatus(),
          r.getCurrency(),
          r.getTotalAmount(),
          r.getDepositAmount());
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("CRM_UNAVAILABLE", "App quotation query unavailable", tid));
    }
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }

  private static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }
}
