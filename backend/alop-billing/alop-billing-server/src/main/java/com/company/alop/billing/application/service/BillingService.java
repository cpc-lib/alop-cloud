package com.company.alop.billing.application.service;

import com.company.alop.billing.infrastructure.persistence.mapper.BillingMapper;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.api.enums.TariffPricingMode;
import com.company.alop.billing.domain.tariff.TariffTier;
import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    Map<String, Object> bill = mapper.findBillForOutbox(tenantId, billId);
    if (bill == null) {
      throw new BusinessException(BILLING_NOT_FOUND);
    }
    String billNo = toStr(col(bill, "bill_no"));
    long agreementId = toLong(col(bill, "agreement_id"));
    long customerId = toLong(col(bill, "customer_id"));
    LocalDate dueDate = toLocalDate(col(bill, "due_date"));
    BigDecimal payableAmount = toDecimal(col(bill, "payable_amount"));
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
      for (Map<String, Object> r : session.getMapper(BillingMapper.class).listDuePlanItems(cutoff, limit)) {
        candidates.add(new DuePlanItem(
            toLong(col(r, "tenant_id")), toLong(col(r, "agreement_id")), toLong(col(r, "id")),
            toLong(col(r, "source_rule_id")), toStr(col(r, "charge_type")),
            toInstant(col(r, "period_start")), toInstant(col(r, "period_end")),
            toLocalDate(col(r, "due_date")), toDecimal(col(r, "planned_amount")),
            toStr(col(r, "calculation_trace"))));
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
      Map<String, Object> r = session.getMapper(BillingMapper.class).findBill(tenantId, billId);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new BillRecord(
          toLong(col(r, "id")), toLong(col(r, "tenant_id")), toStr(col(r, "bill_no")),
          toLong(col(r, "agreement_id")), toLong(col(r, "customer_id")), toDecimal(col(r, "payable_amount")),
          toLocalDate(col(r, "due_date")), toStr(col(r, "status")), toInt(col(r, "version"))));
    }
  }

  public List<Map<String, Object>> listCustomerBills(long tenantId, long customerId, String status) {
    String normStatus = (status != null && !status.isBlank()) ? status.trim() : null;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(BillingMapper.class).listMyBills(tenantId, customerId, normStatus);
    }
  }

  public MaterializePlanResult materializeBillingRules(
      long tenantId, long agreementId, int agreementSnapshotVersion, boolean forceRebuild) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        Map<String, Object> existing = mapper.findBillingPlan(tenantId, agreementId, agreementSnapshotVersion);
        Long existingPlanId = existing != null ? toLong(col(existing, "id")) : null;
        String existingStatus = existing != null ? toStr(col(existing, "status")) : null;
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
          mapper.deleteBillingPlanItems(tenantId, planId);
        }

        for (Map<String, Object> r : mapper.listActiveBillingRules(tenantId, agreementId)) {
          long ruleId = toLong(col(r, "id"));
          String chargeType = toStr(col(r, "charge_type"));
          LocalDate startDate = toLocalDate(col(r, "start_date"));
          LocalDate endDate = toLocalDate(col(r, "end_date"));
          BigDecimal planned = toDecimal(col(r, "unit_price")).multiply(toDecimal(col(r, "quantity")))
              .setScale(2, RoundingMode.HALF_UP);
          mapper.insertBillingPlanItem(
              idGenerator.getAsLong(), tenantId, planId, ruleId, chargeType,
              startDate.atStartOfDay(), endDate.atStartOfDay(), startDate, planned,
              "{\"ruleId\":" + ruleId + ",\"snapshotVersion\":" + agreementSnapshotVersion + "}");
          ruleCount++;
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
      Map<String, Object> r = mapper.findUtilityUsagePeriod(tenantId, usagePeriodId);
      if (r == null) {
        throw new BusinessException(BILLING_NOT_FOUND);
      }
      long meterId = toLong(col(r, "meter_id"));
      String utilityType = toStr(col(r, "utility_type"));
      BigDecimal usage = toDecimal(col(r, "billable_usage"));
      long tariffPlanId = toLong(col(r, "tariff_plan_id"));
      String status = toStr(col(r, "status"));
      List<Map<String, Object>> tariffRows = mapper.listUtilityTariffTiers(tenantId, tariffPlanId);
      BigDecimal estimated;
      if (tariffRows.size() > 1) {
        List<TariffTier> tiers = new ArrayList<>(tariffRows.size());
        for (Map<String, Object> tier : tariffRows) {
          String code = toStr(col(tier, "time_bucket"));
          if (code == null || code.isBlank()) {
            code = "T" + toInt(col(tier, "tier_no"));
          }
          tiers.add(new TariffTier(code, toDecimal(col(tier, "threshold_to")),
              toDecimal(col(tier, "unit_price"))));
        }
        UtilityTariffPlan plan = new UtilityTariffPlan(
            tariffPlanId, tenantId, "preview", TariffPricingMode.TIERED,
            "CNY", null, 1, Instant.MIN, null, tiers);
        estimated = plan.calculate(usage);
      } else {
        BigDecimal unitPrice = mapper.findFirstUtilityTariffTierPrice(tenantId, tariffPlanId);
        if (unitPrice == null) {
          unitPrice = BigDecimal.ONE;
        }
        estimated = usage.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
      }
      return new UtilityPreviewResult(usagePeriodId, meterId, utilityType, usage, tariffPlanId, estimated, status);
    }
  }

  public PropertyFeePreviewResult previewPropertyManagementFee(
      long tenantId, long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd) throws SQLException {
    if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new IllegalArgumentException("Invalid periodStart/periodEnd");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      Map<String, Object> r = session.getMapper(BillingMapper.class).findBillingRule(tenantId, agreementId, ruleId);
      if (r == null) {
        throw new BusinessException(BILLING_NOT_FOUND);
      }
      BigDecimal unitPrice = toDecimal(col(r, "unit_price"));
      BigDecimal quantity = toDecimal(col(r, "quantity"));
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
    long planId = idGenerator.getAsLong();

    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        int nextVer = mapper.nextUtilityTariffPlanVersion(tenantId, code);
        mapper.insertUtilityTariffPlan(
            planId, tenantId, code, utilityType, pricingMode, normCurrency, unitCode, nextVer,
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
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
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

  private static Instant toInstant(Object val) {
    if (val == null) return null;
    if (val instanceof Instant i) return i;
    if (val instanceof Timestamp ts) return ts.toInstant();
    if (val instanceof LocalDateTime ldt) return ldt.toInstant(ZoneOffset.UTC);
    return Instant.parse(String.valueOf(val));
  }

  private static LocalDate toLocalDate(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof Date d) return d.toLocalDate();
    if (val instanceof java.util.Date d) return d.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    return LocalDate.parse(String.valueOf(val));
  }
}
