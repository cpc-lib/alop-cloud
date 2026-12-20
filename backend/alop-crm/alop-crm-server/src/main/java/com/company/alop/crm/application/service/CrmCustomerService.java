package com.company.alop.crm.application.service;

import com.company.alop.crm.infrastructure.persistence.mapper.CrmMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.datascope.DataScopeContext;
import com.company.alop.framework.datascope.DataScopeContextHolder;
import com.company.alop.framework.datascope.DataScopeTargetResolver;
import com.company.alop.framework.datascope.DataScopeType;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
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

  public record CustomerRecord(
      long id, long tenantId, String customerNo, String customerType, String customerName,
      Long ownerUserId, String status, int version) {
  }

  public record OpportunityRecord(
      long opportunityId, long tenantId, String opportunityNo, long customerId,
      String opportunityType, String stage, int version) {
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

  public long createLead(long tenantId, String leadNo, String source, String name, Long ownerUserId)
      throws SQLException {
    long id = idGenerator.getAsLong();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(CrmMapper.class).insertLead(
          id, tenantId, leadNo.trim(), source.trim(), name, ownerUserId, toUtc(clock.instant()));
    }
    return id;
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
      Map<String, Object> r = session.getMapper(CrmMapper.class)
          .findCustomerScoped(tenantId, customerId, scopeMode, scopeUserId, allowedTeamIds);
      if (r == null) {
        return Optional.empty();
      }
      Object owner = col(r, "owner_user_id");
      return Optional.of(new CustomerRecord(
          ((Number) col(r, "id")).longValue(),
          ((Number) col(r, "tenant_id")).longValue(),
          (String) col(r, "customer_no"),
          (String) col(r, "customer_type"),
          (String) col(r, "customer_name"),
          owner == null ? null : ((Number) owner).longValue(),
          (String) col(r, "status"),
          ((Number) col(r, "version")).intValue()));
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

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
