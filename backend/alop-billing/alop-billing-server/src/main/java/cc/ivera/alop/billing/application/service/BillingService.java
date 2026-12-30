package cc.ivera.alop.billing.application.service;

import cc.ivera.alop.billing.infrastructure.persistence.entity.BillRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.BillingPlanItemRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.BillingPlanRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.BillingRuleRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityTariffTierRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityUsagePeriodRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.mapper.BillingMapper;
import cc.ivera.alop.billing.domain.billitem.BillItem;
import cc.ivera.alop.billing.api.enums.TariffPricingMode;
import cc.ivera.alop.billing.domain.model.BillingDomainException;
import cc.ivera.alop.billing.domain.tariff.TariffTier;
import cc.ivera.alop.billing.domain.tariff.UtilityTariffPlan;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS Billing service (BIL-001: bill + traceable bill_item generation & issuance).
 */
public class BillingService {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(18);

  public BillingService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null);
  }

  public BillingService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null);
  }

  public BillingService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(BillingMapper.class),
            List.of("mapper/BillingMapper.xml")),
        idGenerator,
        clock,
        outboxStore,
        internalContextProvider);
  }

  public BillingService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public static final ErrorDefinition BILLING_NOT_FOUND =
      new ErrorDefinition("BILLING_RESOURCE_NOT_FOUND", 404, false, "Billing resource not found");

  public record BillItemCmd(
      String chargeType, String description, BigDecimal quantity, BigDecimal unitPrice,
      BigDecimal discountAmount, long sourceRuleId, String calculationTraceJson) {}

  public record BillRecord(
      long id, long tenantId, String billNo, long agreementId, long customerId,
      BigDecimal payableAmount, LocalDate dueDate, String status, int version) {}

  public record MaterializePlanResult(
      long billingPlanId, long agreementId, int planVersion, int materializedRuleCount, String status) {}

  public record UtilityPreviewResult(
      long usagePeriodId, long meterId, String utilityType, BigDecimal billableUsage,
      long tariffPlanId, BigDecimal estimatedAmount, String status) {}

  public record PropertyFeePreviewResult(
      long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd,
      long days, BigDecimal unitPrice, BigDecimal quantity, BigDecimal previewAmount) {}

  public record TariffTierCmd(String tierCode, BigDecimal upperBound, BigDecimal unitPrice) {}

  public record TouRateCmd(String periodCode, BigDecimal unitPrice) {}

  public record UtilityTariffPlanView(
      long id, long tenantId, String tariffCode, String utilityType, String pricingMode,
      String currency, String unitCode, int versionNo, String status) {}

  public BillRecord createDraftBill(
      long tenantId, String billNo, long agreementId, long customerId,
      Instant periodStart, Instant periodEnd, LocalDate dueDate, List<BillItemCmd> items) throws SQLException {
    if (items == null || items.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long billId = idGenerator.getAsLong();
    List<BillItem> domainItems = new ArrayList<>(items.size());
    BigDecimal totalOriginal = BigDecimal.ZERO;
    BigDecimal totalPayable = BigDecimal.ZERO;
    for (BillItemCmd item : items) {
      BillItem domainItem = new BillItem(
          idGenerator.getAsLong(), tenantId, item.chargeType(), item.description(), item.quantity(),
          item.unitPrice(), item.discountAmount(), item.sourceRuleId(),
          item.calculationTraceJson() != null ? item.calculationTraceJson() : "{}");
      domainItems.add(domainItem);
      totalOriginal = totalOriginal.add(domainItem.originalAmount());
      totalPayable = totalPayable.add(domainItem.finalAmount());
    }
    String normBillNo = billNo.trim();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        mapper.insertBill(
            billId, tenantId, normBillNo, agreementId, customerId,
            toUtc(periodStart), toUtc(periodEnd), totalOriginal, totalPayable, dueDate);
        for (BillItem item : domainItems) {
          mapper.insertBillItem(
              item.id(), tenantId, billId, item.chargeType().name(), item.description(),
              item.quantity(), item.unitPrice(), item.originalAmount(), item.discountAmount(),
              item.finalAmount(), item.sourceRuleId(), item.calculationTrace());
        }
        session.commit();
        committed = true;
        return new BillRecord(billId, tenantId, normBillNo, agreementId, customerId, totalPayable, dueDate, "DRAFT", 0);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public void issueBill(long tenantId, long billId, int expectedVersion) throws SQLException {
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        if (mapper.issueBill(tenantId, billId, expectedVersion, toUtc(now)) != 1) {
          session.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueueBillIssued(session, mapper, tenantId, billId, expectedVersion + 1, now);
        }
        session.commit();
        committed = true;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private void enqueueBillIssued(
      SqlSession session, BillingMapper mapper, long tenantId, long billId, long aggregateVersion, Instant now)
      throws SQLException {
    BillRowEntity bill = mapper.findBillForOutbox(tenantId, billId);
    if (bill == null) {
      throw new BusinessException(BILLING_NOT_FOUND);
    }
    String billNo = bill.getBillNo();
    long agreementId = bill.getAgreementId();
    long customerId = bill.getCustomerId();
    LocalDate dueDate = bill.getDueDate();
    BigDecimal payableAmount = bill.getPayableAmount();
    String ct = mapper.findFirstBillItemChargeType(tenantId, billId);
    String chargeType = (ct != null && !ct.isBlank()) ? ct.trim().toUpperCase() : "RENT";
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"billing.bill.issued.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Bill\",\"aggregateId\":\"" + billId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"billId\":" + billId
        + ",\"billNo\":\"" + escapeJson(billNo)
        + "\",\"agreementId\":" + agreementId
        + ",\"customerId\":" + customerId
        + ",\"chargeType\":\"" + escapeJson(chargeType)
        + "\",\"dueDate\":\"" + dueDate
        + "\",\"payableAmount\":\"" + payableAmount.toPlainString()
        + "\",\"currency\":\"CNY\"}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Bill",
        Long.toString(billId), aggregateVersion, "billing.bill.issued.v1", "1.0", payload);
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-billing", evt);
  }

  /**
   * Idempotently generates {@code DRAFT} bills from active {@code billing_plan_item} rows due on or
   * before {@code targetDate}. Uses deterministic {@code bill_no = "PLAN-<planItemId>"} so concurrent
   * replicas never duplicate bills (protected by {@code uk_bill (tenant_id, bill_no)}).
   */
  public int generateDuePeriodicBills(LocalDate targetDate, int batchSize) throws SQLException {
    LocalDate cutoff = targetDate == null ? LocalDate.now(clock) : targetDate;
    int limit = Math.max(1, Math.min(batchSize, 500));
    record DuePlanItem(
        long tenantId, long agreementId, long planItemId, long sourceRuleId, String chargeType,
        Instant periodStart, Instant periodEnd, LocalDate dueDate, BigDecimal plannedAmount, String calcTrace) {}
    List<DuePlanItem> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (BillingPlanItemRowEntity r : session.getMapper(BillingMapper.class).listDuePlanItems(cutoff, limit)) {
        candidates.add(new DuePlanItem(
            r.getTenantId(), r.getAgreementId(), r.getId(),
            r.getSourceRuleId(), r.getChargeType(),
            toInstant(r.getPeriodStart()), toInstant(r.getPeriodEnd()),
            r.getDueDate(), r.getPlannedAmount(),
            r.getCalculationTrace()));
      }
    }
    int created = 0;
    for (DuePlanItem item : candidates) {
      String billNo = "PLAN-" + item.planItemId();
      if (billNoExists(item.tenantId(), billNo)) {
        continue;
      }
      long customerId = findLastAgreementCustomerId(item.tenantId(), item.agreementId());
      try {
        createDraftBill(
            item.tenantId(), billNo, item.agreementId(), customerId,
            item.periodStart(), item.periodEnd(), item.dueDate(),
            List.of(new BillItemCmd(
                item.chargeType(), "Periodic " + item.chargeType() + " (" + item.dueDate() + ")",
                BigDecimal.ONE, item.plannedAmount(), BigDecimal.ZERO,
                item.sourceRuleId(), item.calcTrace())));
        created++;
      } catch (PersistenceException ex) {
        if (ex.getCause() instanceof SQLException sqlEx
            && (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState()))) {
          continue;
        }
        throw ex;
      } catch (SQLException ex) {
        if (ex.getErrorCode() == 1062 || "23505".equals(ex.getSQLState())) {
          continue;
        }
        throw ex;
      }
    }
    return created;
  }

  private boolean billNoExists(long tenantId, String billNo) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(BillingMapper.class).existsBillByNo(tenantId, billNo) != null;
    }
  }

  private long findLastAgreementCustomerId(long tenantId, long agreementId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Long id = session.getMapper(BillingMapper.class).findLastAgreementCustomerId(tenantId, agreementId);
      return id != null ? id : 0L;
    }
  }

  public Optional<BillRecord> findBill(long tenantId, long billId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillRowEntity r = session.getMapper(BillingMapper.class).findBill(tenantId, billId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new BillRecord(
          r.getId(), r.getTenantId(), r.getBillNo(),
          r.getAgreementId(), r.getCustomerId(), r.getPayableAmount(),
          r.getDueDate(), r.getStatus(), r.getVersion() == null ? 0 : r.getVersion()));
    }
  }

  public record CustomerBillSummary(
      long id, String billNo, long agreementId, long customerId,
      BigDecimal payableAmount, LocalDate dueDate, String status, int version) {}

  public List<CustomerBillSummary> listCustomerBills(long tenantId, long customerId, String status) {
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(BillingMapper.class).listMyBills(tenantId, customerId, normStatus).stream()
          .map(r -> new CustomerBillSummary(
              r.getId(),
              r.getBillNo(),
              r.getAgreementId(),
              r.getCustomerId(),
              r.getPayableAmount(),
              r.getDueDate(),
              r.getStatus(),
              r.getVersion() == null ? 0 : r.getVersion()))
          .toList();
    }
  }

  public MaterializePlanResult materializeBillingRules(
      long tenantId, long agreementId, int agreementSnapshotVersion, boolean forceRebuild) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        BillingPlanRowEntity existing = mapper.findBillingPlan(tenantId, agreementId, agreementSnapshotVersion);
        Long existingPlanId = existing != null ? existing.getId() : null;
        String existingStatus = existing != null ? existing.getStatus() : null;
        if (existingPlanId != null && !forceRebuild) {
          int existingCount = mapper.countBillingPlanItems(tenantId, existingPlanId);
          session.rollback();
          return new MaterializePlanResult(
              existingPlanId, agreementId, agreementSnapshotVersion, existingCount, existingStatus);
        }

        int ruleCount = 0;
        long planId = existingPlanId != null ? existingPlanId : idGenerator.getAsLong();
        if (existingPlanId == null) {
          mapper.insertBillingPlan(planId, tenantId, agreementId, agreementSnapshotVersion, now);
        } else {
          if (mapper.claimBillingPlanForRebuild(tenantId, planId, now) != 1) {
            session.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
          mapper.deleteBillingPlanItems(tenantId, planId);
        }

        for (BillingRuleRowEntity r : mapper.listActiveBillingRules(tenantId, agreementId)) {
          long ruleId = r.getId();
          String chargeType = r.getChargeType();
          LocalDate startDate = r.getStartDate();
          LocalDate endDate = r.getEndDate();
          BigDecimal planned = r.getUnitPrice().multiply(r.getQuantity())
              .setScale(2, RoundingMode.HALF_UP);
          mapper.insertBillingPlanItem(
              idGenerator.getAsLong(), tenantId, planId, ruleId, chargeType,
              startDate.atStartOfDay(), endDate.atStartOfDay(), startDate, planned,
              "{\"ruleId\":" + ruleId + ",\"snapshotVersion\":" + agreementSnapshotVersion + "}");
          ruleCount++;
        }
        if (existingPlanId != null) {
          mapper.finalizeBillingPlanActive(tenantId, planId, now);
        }
        session.commit();
        committed = true;
        return new MaterializePlanResult(planId, agreementId, agreementSnapshotVersion, ruleCount, "ACTIVE");
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public UtilityPreviewResult previewUtilityCharge(long tenantId, long usagePeriodId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingMapper mapper = session.getMapper(BillingMapper.class);
      UtilityUsagePeriodRowEntity r = mapper.findUtilityUsagePeriod(tenantId, usagePeriodId);
      if (r == null) {
        throw new BusinessException(BILLING_NOT_FOUND);
      }
      long meterId = r.getMeterId();
      String utilityType = r.getUtilityType();
      BigDecimal usage = r.getBillableUsage();
      long tariffPlanId = r.getTariffPlanId();
      String status = r.getStatus();
      UtilityTariffPlanRowEntity planRow = mapper.findUtilityTariffPlanById(tenantId, tariffPlanId);
      TariffPricingMode pricingMode = (planRow != null && planRow.getPricingMode() != null)
          ? TariffPricingMode.valueOf(planRow.getPricingMode().trim().toUpperCase())
          : null;
      List<UtilityTariffTierRowEntity> tariffRows = mapper.listUtilityTariffTiers(tenantId, tariffPlanId);
      if (pricingMode == TariffPricingMode.TIME_OF_USE) {
        throw new BillingDomainException(
            "UTILITY_TOU_USAGE_REQUIRED",
            "Time-of-use tariff requires peak/flat/valley usage buckets; use /api/admin/v1/billing/utility/simulate");
      }
      BigDecimal effectiveUsage = usage;
      BigDecimal minCharge = BigDecimal.ZERO;
      if (planRow != null) {
        BigDecimal lossPct = planRow.getLossFactorPct() != null ? planRow.getLossFactorPct() : BigDecimal.ZERO;
        if (lossPct.signum() > 0) {
          effectiveUsage = usage.multiply(
              BigDecimal.ONE.add(lossPct.divide(BigDecimal.valueOf(100), 8, RoundingMode.HALF_UP)))
              .setScale(6, RoundingMode.HALF_UP);
        }
        if (planRow.getMinChargeAmount() != null && planRow.getMinChargeAmount().signum() > 0) {
          minCharge = planRow.getMinChargeAmount();
        }
      }
      BigDecimal estimated;
      if (pricingMode == TariffPricingMode.TIERED || (pricingMode == null && tariffRows.size() > 1)) {
        List<TariffTier> tiers = new ArrayList<>(tariffRows.size());
        for (UtilityTariffTierRowEntity tier : tariffRows) {
          String code = tier.getTimeBucket();
          if (code == null || code.isBlank()) {
            code = "T" + (tier.getTierNo() == null ? 0 : tier.getTierNo());
          }
          tiers.add(new TariffTier(code, tier.getThresholdTo(), tier.getUnitPrice()));
        }
        UtilityTariffPlan plan = new UtilityTariffPlan(
            tariffPlanId, tenantId, planRow != null ? planRow.getTariffCode() : "preview", TariffPricingMode.TIERED,
            planRow != null && planRow.getCurrency() != null ? planRow.getCurrency() : "CNY",
            planRow != null ? planRow.getUnitCode() : null,
            planRow != null && planRow.getVersionNo() != null ? planRow.getVersionNo() : 1,
            Instant.MIN, null, tiers);
        estimated = plan.calculate(effectiveUsage);
      } else {
        BigDecimal unitPrice = mapper.findFirstUtilityTariffTierPrice(tenantId, tariffPlanId);
        if (unitPrice == null) {
          unitPrice = BigDecimal.ONE;
        }
        estimated = effectiveUsage.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
      }
      if (estimated.compareTo(minCharge) < 0) {
        estimated = minCharge.setScale(2, RoundingMode.HALF_UP);
      }
      return new UtilityPreviewResult(usagePeriodId, meterId, utilityType, effectiveUsage, tariffPlanId, estimated, status);
    }
  }

  public PropertyFeePreviewResult previewPropertyManagementFee(
      long tenantId, long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd) throws SQLException {
    if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new IllegalArgumentException("Invalid periodStart/periodEnd");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingRuleRowEntity r = session.getMapper(BillingMapper.class).findBillingRule(tenantId, agreementId, ruleId);
      if (r == null) {
        throw new BusinessException(BILLING_NOT_FOUND);
      }
      BigDecimal unitPrice = r.getUnitPrice();
      BigDecimal quantity = r.getQuantity();
      long days = ChronoUnit.DAYS.between(periodStart, periodEnd) + 1;
      BigDecimal monthly = unitPrice.multiply(quantity);
      BigDecimal preview = monthly.multiply(BigDecimal.valueOf(days))
          .divide(BigDecimal.valueOf(30), 2, RoundingMode.HALF_UP);
      return new PropertyFeePreviewResult(agreementId, ruleId, periodStart, periodEnd, days, unitPrice, quantity, preview);
    }
  }

  public UtilityTariffPlanView createUtilityTariffPlan(
      long tenantId, String tariffPlanCode, String chargeType, String tariffMode, String currency,
      BigDecimal flatUnitPrice, List<TariffTierCmd> tiers, List<TouRateCmd> timeOfUseRates,
      Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    if (tariffPlanCode == null || tariffPlanCode.isBlank() || chargeType == null || tariffMode == null || currency == null) {
      throw new IllegalArgumentException("tariffPlanCode, chargeType, tariffMode, currency are required");
    }
    Instant now = clock.instant();
    Instant effFrom = effectiveFrom != null ? effectiveFrom : now;
    String code = tariffPlanCode.trim();
    String utilityType = chargeType.trim().toUpperCase();
    String pricingMode = tariffMode.trim().toUpperCase();
    String normCurrency = currency.trim().toUpperCase();
    String unitCode = utilityType.contains("WATER") ? "M3" : "KWH";
    for (int attempt = 0; attempt < 3; attempt++) {
      long planId = idGenerator.getAsLong();
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        boolean committed = false;
        try {
          BillingMapper mapper = session.getMapper(BillingMapper.class);
          int nextVer = mapper.nextUtilityTariffPlanVersion(tenantId, code);
          mapper.insertUtilityTariffPlan(
              planId, tenantId, code, code, utilityType, pricingMode, normCurrency, unitCode, nextVer,
              toUtc(effFrom), effectiveTo == null ? null : toUtc(effectiveTo), toUtc(now));
          if ("TIERED".equals(pricingMode) && tiers != null) {
            BigDecimal prevBound = BigDecimal.ZERO;
            int idx = 1;
            for (TariffTierCmd tier : tiers) {
              mapper.insertUtilityTariffTier(
                  idGenerator.getAsLong(), tenantId, planId, idx++, prevBound, tier.upperBound(), null, tier.unitPrice());
              prevBound = tier.upperBound() != null ? tier.upperBound() : prevBound;
            }
          } else if ("TIME_OF_USE".equals(pricingMode) && timeOfUseRates != null) {
            int idx = 1;
            for (TouRateCmd rate : timeOfUseRates) {
              mapper.insertUtilityTariffTier(
                  idGenerator.getAsLong(), tenantId, planId, idx++, BigDecimal.ZERO, null, rate.periodCode(), rate.unitPrice());
            }
          } else if (flatUnitPrice != null) {
            mapper.insertUtilityTariffTier(
                idGenerator.getAsLong(), tenantId, planId, 1, BigDecimal.ZERO, null, "FLAT", flatUnitPrice);
          }
          session.commit();
          committed = true;
          return new UtilityTariffPlanView(
              planId, tenantId, code, utilityType, pricingMode, normCurrency, unitCode, nextVer, "ACTIVE");
        } catch (RuntimeException ex) {
          if (!committed) {
            session.rollback();
          }
          if (isDuplicateKey(ex)) {
            if (attempt == 2) {
              throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
            }
            continue;
          }
          throw ex;
        } finally {
          if (!committed) {
            session.rollback();
          }
        }
      }
    }
    throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
  }

  private static boolean isDuplicateKey(Throwable ex) {
    for (Throwable t = ex; t != null; t = t.getCause()) {
      if (t instanceof SQLException sqlEx) {
        if (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState())
            || "23000".equals(sqlEx.getSQLState())) {
          return true;
        }
      }
    }
    return false;
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
