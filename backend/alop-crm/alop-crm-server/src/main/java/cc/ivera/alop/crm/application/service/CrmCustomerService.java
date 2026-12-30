package cc.ivera.alop.crm.application.service;

import cc.ivera.alop.crm.infrastructure.persistence.entity.CustomerRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.LeadRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.OpportunityRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.entity.ViewingAppointmentRowEntity;
import cc.ivera.alop.crm.infrastructure.persistence.mapper.CrmMapper;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeContextHolder;
import cc.ivera.alop.framework.datascope.DataScopeTargetResolver;
import cc.ivera.alop.framework.datascope.DataScopeType;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, tenant-scoped MyBatis-Plus + XML CRM Lead, Customer, Opportunity, Quotation &
 * Ownership Transfer service. Uses optimistic CAS on versions (zero row locks).
 */
public class CrmCustomerService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final DataScopeTargetResolver targetResolver;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(19);

  public CrmCustomerService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null);
  }

  public CrmCustomerService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public CrmCustomerService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, DataScopeTargetResolver targetResolver) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(CrmMapper.class),
        List.of("mapper/CrmMapper.xml")), idGenerator, clock, targetResolver);
  }

  public CrmCustomerService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock, DataScopeTargetResolver targetResolver) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.targetResolver = targetResolver;
  }

  public record LeadRecord(
      long id, long tenantId, String leadNo, String source, String name,
      Long ownerUserId, String status, int version) {
  }

  public record CustomerRecord(
      long id, long tenantId, String customerNo, String customerType, String customerName,
      Long ownerUserId, String status, int version) {
  }

  public record OpportunityRecord(
      long opportunityId, long tenantId, String opportunityNo, long customerId,
      String opportunityType, String stage, int version) {
  }

  public record ViewingRecord(
      long viewingId, String viewingNo, long customerId, Instant appointmentTime,
      long advisorId, String status, String intentionLevel) {
  }

  public record QuotationItemCmd(
      long resourceUnitId, long offeringId, Instant startTime, Instant endTime,
      BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount) {
  }

  public record QuotationResult(
      long quotationId, String quotationNo, long quotationVersionId, int versionNo,
      BigDecimal subtotalAmount, BigDecimal totalAmount, String status) {
  }

  public record QuotationVersionState(long quotationId, int versionNo, String status) {
  }

  public static final ErrorDefinition CRM_RESOURCE_NOT_FOUND =
      new ErrorDefinition("CRM_RESOURCE_NOT_FOUND", 404, false, "CRM resource not found");
  public static final ErrorDefinition CRM_INVALID_STAGE_TRANSITION =
      new ErrorDefinition("CRM_INVALID_STAGE_TRANSITION", 409, false, "Invalid CRM opportunity stage transition");
  public static final ErrorDefinition CRM_LOST_REASON_REQUIRED =
      new ErrorDefinition("CRM_LOST_REASON_REQUIRED", 400, false, "lostReason is required when marking opportunity LOST");

  private static final Map<String, Set<String>> ALLOWED_OPP_STAGE_TRANSITIONS = Map.of(
      "NEW", Set.of("QUALIFIED", "LOST"),
      "QUALIFIED", Set.of("MATCHING", "VIEWING", "QUOTATION", "LOST"),
      "MATCHING", Set.of("VIEWING", "QUOTATION", "LOST"),
      "VIEWING", Set.of("QUOTATION", "NEGOTIATION", "LOST"),
      "QUOTATION", Set.of("NEGOTIATION", "RESERVATION", "LOST"),
      "NEGOTIATION", Set.of("RESERVATION", "CONTRACTING", "LOST"),
      "RESERVATION", Set.of("CONTRACTING", "WON", "LOST"),
      "CONTRACTING", Set.of("WON", "LOST"),
      "LOST", Set.of("QUALIFIED"));

  public long createLead(long tenantId, String leadNo, String source, String name, Long ownerUserId)
      throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(CrmMapper.class).insertLead(
          id, tenantId, leadNo.trim(), source.trim(), name, ownerUserId, toUtc(clock.instant()));
    }
    return id;
  }

  public List<LeadRecord> listLeads(long tenantId, String status, int limit) throws SQLException {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    String normStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(CrmMapper.class).listLeads(tenantId, normStatus, safeLimit).stream()
          .map(r -> new LeadRecord(
              r.getId(), r.getTenantId(), r.getLeadNo(), r.getSource(), r.getName(),
              r.getOwnerUserId(), r.getStatus(), r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  /**
   * Atomically converts a CRM lead ({@code NEW|CONTACTING|QUALIFIED -> CONVERTED}) and creates
   * the corresponding {@code customer} inside one explicit local transaction.
   */
  public CustomerRecord convertLead(
      long tenantId, long leadId, String customerNo, String customerType, String customerName, Long ownerUserId)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    String resolvedNo = (customerNo == null || customerNo.isBlank())
        ? "CUS-" + idGenerator.getAsLong() : customerNo.trim();
    String resolvedType = (customerType == null || customerType.isBlank())
        ? "ENTERPRISE" : customerType.trim().toUpperCase(Locale.ROOT);
    String resolvedName = customerName == null ? "" : customerName.trim();
    if (resolvedName.isBlank()) {
      throw new IllegalArgumentException("customerName must not be blank");
    }
    long customerId = idGenerator.getAsLong();
    return inLocalTransaction(mapper -> {
      LeadRowEntity lead = mapper.findLead(tenantId, leadId);
      if (lead == null) {
        throw new BusinessException(CRM_RESOURCE_NOT_FOUND);
      }
      int expectedVersion = lead.getVersion() == null ? 0 : lead.getVersion();
      if (mapper.convertLeadCas(tenantId, leadId, expectedVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      Long effectiveOwner = ownerUserId != null ? ownerUserId : lead.getOwnerUserId();
      mapper.insertCustomer(customerId, tenantId, resolvedNo, resolvedType, resolvedName, effectiveOwner, now);
      return new CustomerRecord(customerId, tenantId, resolvedNo, resolvedType, resolvedName,
          effectiveOwner, "ACTIVE", 0);
    });
  }

  public CustomerRecord createCustomer(
      long tenantId, String customerNo, String customerType, String customerName, Long ownerUserId)
      throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(CrmMapper.class).insertCustomer(
          id, tenantId, customerNo.trim(), customerType.trim(), customerName.trim(),
          ownerUserId, toUtc(clock.instant()));
    }
    return new CustomerRecord(id, tenantId, customerNo.trim(), customerType.trim(), customerName.trim(),
        ownerUserId, "ACTIVE", 0);
  }

  public Optional<CustomerRecord> findCustomer(long tenantId, long customerId) throws SQLException {
    String scopeMode = "ALL";
    Long scopeUserId = null;
    List<Long> allowedTeamIds = List.of();
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds != null && ds.tenantId() == tenantId) {
      if (ds.scopeType() == DataScopeType.SELF) {
        scopeMode = "SELF";
        scopeUserId = ds.userId();
      } else if (ds.scopeType() == DataScopeType.TEAM) {
        if (targetResolver != null) {
          DataScopeTargetResolver.ResolvedTargets resolved = targetResolver.resolve(ds);
          if (resolved != null && resolved.allowedTeamIds() != null) {
            allowedTeamIds = resolved.allowedTeamIds();
          }
        }
        scopeMode = allowedTeamIds.isEmpty() ? "DENY" : "TEAM";
        scopeUserId = ds.userId();
      } else if (ds.scopeType() == DataScopeType.ORG_ONLY || ds.scopeType() == DataScopeType.ORG_AND_SUB) {
        scopeMode = "DENY";
      }
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      CustomerRowEntity r = session.getMapper(CrmMapper.class)
          .findCustomerScoped(tenantId, customerId, scopeMode, scopeUserId, allowedTeamIds);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new CustomerRecord(
          r.getId(),
          r.getTenantId(),
          r.getCustomerNo(),
          r.getCustomerType(),
          r.getCustomerName(),
          r.getOwnerUserId(),
          r.getStatus(),
          r.getVersion() == null ? 0 : r.getVersion()));
    }
  }

  public void transferCustomerOwnership(
      long tenantId, long customerId, int expectedVersion, long newOwnerId, String reason, long actorUserId)
      throws SQLException {
    CustomerRecord current = findCustomer(tenantId, customerId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      CrmMapper mapper = session.getMapper(CrmMapper.class);
      try {
        if (mapper.transferCustomerOwnershipCas(tenantId, customerId, expectedVersion, newOwnerId, now) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        mapper.insertCustomerOwnershipHistory(
            idGenerator.getAsLong(), tenantId, customerId, current.ownerUserId(), newOwnerId, reason, actorUserId, now);
        session.commit();
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public OpportunityRecord createOpportunity(
      long tenantId, String opportunityNo, long customerId, String opportunityType,
      Instant expectedStart, Instant expectedEnd, Long ownerUserId) throws SQLException {
    if (opportunityType == null || opportunityType.isBlank()) {
      throw new IllegalArgumentException("opportunityType must not be blank");
    }
    findCustomer(tenantId, customerId)
        .orElseThrow(() -> new BusinessException(CRM_RESOURCE_NOT_FOUND));
    long id = idGenerator.getAsLong();
    String resolvedNo = (opportunityNo == null || opportunityNo.isBlank())
        ? "OPP-" + id : opportunityNo.trim();
    String resolvedType = opportunityType.trim();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(CrmMapper.class).insertOpportunity(
          id, tenantId, resolvedNo, customerId, resolvedType,
          toUtc(expectedStart), toUtc(expectedEnd), ownerUserId, toUtc(clock.instant()));
    }
    return new OpportunityRecord(id, tenantId, resolvedNo, customerId, resolvedType, "QUALIFIED", 0);
  }

  public List<OpportunityRecord> listOpportunities(long tenantId, Long customerId, String stage, int limit)
      throws SQLException {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    String normStage = (stage == null || stage.isBlank()) ? null : stage.trim().toUpperCase(Locale.ROOT);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(CrmMapper.class).listOpportunities(tenantId, customerId, normStage, safeLimit).stream()
          .map(r -> new OpportunityRecord(
              r.getId(), r.getTenantId(), r.getOpportunityNo(), r.getCustomerId(),
              r.getOpportunityType(), r.getStage(), r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  /**
   * Command-driven Opportunity stage advancement aligned with {@code crm/STATE-MACHINE.md}.
   * Atomically updates {@code opportunity.stage} with CAS version guard and appends an immutable
   * {@code opportunity_stage_history} record.
   */
  public OpportunityRecord advanceOpportunityStage(
      long tenantId, long opportunityId, int expectedVersion, String targetStage,
      String reason, String lostReasonCode, long actorUserId) throws SQLException {
    if (targetStage == null || targetStage.isBlank()) {
      throw new IllegalArgumentException("targetStage must not be blank");
    }
    String normTarget = targetStage.trim().toUpperCase(Locale.ROOT);
    if ("LOST".equals(normTarget) && (reason == null || reason.isBlank())) {
      throw new BusinessException(CRM_LOST_REASON_REQUIRED);
    }
    LocalDateTime now = toUtc(clock.instant());
    return inLocalTransaction(mapper -> {
      OpportunityRowEntity current = mapper.findOpportunity(tenantId, opportunityId);
      if (current == null) {
        throw new BusinessException(CRM_RESOURCE_NOT_FOUND);
      }
      String fromStage = current.getStage();
      Set<String> allowed = ALLOWED_OPP_STAGE_TRANSITIONS.getOrDefault(fromStage, Set.of());
      if (!allowed.contains(normTarget)) {
        throw new BusinessException(CRM_INVALID_STAGE_TRANSITION);
      }
      String safeLostCode = "LOST".equals(normTarget)
          ? (lostReasonCode != null && !lostReasonCode.isBlank() ? lostReasonCode.trim() : "OTHER")
          : null;
      String safeLostReason = "LOST".equals(normTarget) ? reason.trim() : null;
      if (mapper.advanceOpportunityStageCas(
          tenantId, opportunityId, expectedVersion, fromStage, normTarget, now, safeLostCode, safeLostReason) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertOpportunityStageHistory(
          idGenerator.getAsLong(), tenantId, opportunityId, fromStage, normTarget,
          actorUserId, now, reason != null ? reason.trim() : null);
      return new OpportunityRecord(
          current.getId(), current.getTenantId(), current.getOpportunityNo(),
          current.getCustomerId(), current.getOpportunityType(), normTarget, expectedVersion + 1);
    });
  }

  public ViewingRecord completeViewing(
      long tenantId, long viewingId, String customerFeedback, String intentionLevel, String advisorComment)
      throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    String normIntention = (intentionLevel == null || intentionLevel.isBlank())
        ? null : intentionLevel.trim().toUpperCase(Locale.ROOT);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      CrmMapper mapper = session.getMapper(CrmMapper.class);
      ViewingAppointmentRowEntity existing = mapper.findViewing(tenantId, viewingId);
      if (existing == null) {
        throw new BusinessException(CRM_RESOURCE_NOT_FOUND);
      }
      if (mapper.completeViewingCas(
          tenantId, viewingId, now, customerFeedback, normIntention, advisorComment) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      ViewingAppointmentRowEntity updated = mapper.findViewing(tenantId, viewingId);
      return new ViewingRecord(
          updated.getId(), updated.getViewingNo(), updated.getCustomerId(),
          updated.getAppointmentTime() == null ? null : updated.getAppointmentTime().toInstant(ZoneOffset.UTC),
          updated.getAdvisorId() == null ? 0L : updated.getAdvisorId(),
          updated.getStatus(), updated.getIntentionLevel());
    }
  }

  public QuotationResult createQuotation(
      long tenantId, String quotationNo, long customerId, long opportunityId, Instant validUntil,
      String currency, BigDecimal discountAmount, BigDecimal depositAmount, Integer billingCycleMonths,
      long createdBy, List<QuotationItemCmd> items) throws SQLException {
    if (items == null || items.isEmpty()) {
      throw new IllegalArgumentException("items must not be empty");
    }
    findCustomer(tenantId, customerId)
        .orElseThrow(() -> new BusinessException(CRM_RESOURCE_NOT_FOUND));
    Instant now = clock.instant();
    Instant resolvedValidUntil = validUntil != null ? validUntil : now.plusSeconds(7 * 86400L);
    String resolvedCurrency = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase(Locale.ROOT);
    BigDecimal headerDiscount = discountAmount != null ? discountAmount : BigDecimal.ZERO;
    BigDecimal resolvedDeposit = depositAmount != null ? depositAmount : BigDecimal.ZERO;

    BigDecimal subtotal = BigDecimal.ZERO;
    for (QuotationItemCmd item : items) {
      BigDecimal qty = item.quantity() != null ? item.quantity() : BigDecimal.ONE;
      BigDecimal lineGross = qty.multiply(item.unitPrice());
      BigDecimal lineDisc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
      subtotal = subtotal.add(lineGross.subtract(lineDisc));
    }
    BigDecimal total = subtotal.subtract(headerDiscount).max(BigDecimal.ZERO);

    long quotationId = idGenerator.getAsLong();
    long quotationVersionId = idGenerator.getAsLong();
    String resolvedNo = (quotationNo == null || quotationNo.isBlank())
        ? "QT-" + quotationId : quotationNo.trim();
    LocalDateTime nowUtc = toUtc(now);

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      CrmMapper mapper = session.getMapper(CrmMapper.class);
      try {
        mapper.insertQuotation(quotationId, tenantId, resolvedNo, customerId, opportunityId);
        mapper.insertQuotationVersion(
            quotationVersionId, tenantId, quotationId, resolvedCurrency, nowUtc, toUtc(resolvedValidUntil),
            subtotal, headerDiscount, total, resolvedDeposit, billingCycleMonths, createdBy, nowUtc);
        for (QuotationItemCmd item : items) {
          BigDecimal qty = item.quantity() != null ? item.quantity() : BigDecimal.ONE;
          BigDecimal lineDisc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
          BigDecimal finalAmt = qty.multiply(item.unitPrice()).subtract(lineDisc);
          mapper.insertQuotationItem(
              idGenerator.getAsLong(), tenantId, quotationVersionId, item.resourceUnitId(), item.offeringId(),
              toUtc(item.startTime()), toUtc(item.endTime()), qty, item.unitPrice(), lineDisc, finalAmt);
        }
        session.commit();
        return new QuotationResult(quotationId, resolvedNo, quotationVersionId, 1, subtotal, total, "DRAFT");
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  public QuotationVersionState sendQuotationVersion(long tenantId, long quotationId, int versionNo)
      throws SQLException {
    return transitionQuotationVersion(tenantId, quotationId, versionNo, List.of("DRAFT"), "SENT");
  }

  public QuotationVersionState acceptQuotationVersion(long tenantId, long quotationId, int versionNo)
      throws SQLException {
    return transitionQuotationVersion(tenantId, quotationId, versionNo, List.of("DRAFT", "SENT"), "ACCEPTED");
  }

  private QuotationVersionState transitionQuotationVersion(
      long tenantId, long quotationId, int versionNo, List<String> allowedFrom, String targetStatus)
      throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      CrmMapper mapper = session.getMapper(CrmMapper.class);
      try {
        Integer quotationVersion = mapper.findQuotationVersion(tenantId, quotationId);
        if (quotationVersion == null) {
          session.rollback();
          throw new BusinessException(CRM_RESOURCE_NOT_FOUND);
        }
        if (mapper.updateQuotationVersionStatus(tenantId, quotationId, versionNo, targetStatus, allowedFrom) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (mapper.updateQuotationStatusCas(tenantId, quotationId, targetStatus, quotationVersion) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        session.commit();
        return new QuotationVersionState(quotationId, versionNo, targetStatus);
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  @FunctionalInterface
  private interface TxMapperAction<T> { T run(CrmMapper mapper) throws SQLException; }

  private <T> T inLocalTransaction(TxMapperAction<T> action) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      if (conn.getAutoCommit()) {
        conn.setAutoCommit(false);
        switchedAutoCommit = true;
      }
      try {
        T result = action.run(session.getMapper(CrmMapper.class));
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        return result;
      } catch (SQLException | RuntimeException | Error ex) {
        try {
          if (switchedAutoCommit) {
            conn.rollback();
          } else {
            session.rollback();
          }
        } catch (SQLException | RuntimeException rbEx) {
          ex.addSuppressed(rbEx);
        }
        throw ex;
      } finally {
        if (switchedAutoCommit) {
          try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
