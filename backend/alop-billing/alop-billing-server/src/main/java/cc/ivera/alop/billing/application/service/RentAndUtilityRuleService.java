package cc.ivera.alop.billing.application.service;

import cc.ivera.alop.billing.infrastructure.persistence.entity.RentPricingRuleRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityTariffPlanRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.entity.UtilityTariffTierRowEntity;
import cc.ivera.alop.billing.infrastructure.persistence.mapper.BillingMapper;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS service managing reusable Rent Pricing Rules and
 * Utility Tariff Policies (FLAT / TIERED / TIME_OF_USE) with deterministic BigDecimal simulators.
 */
public class RentAndUtilityRuleService {

  public static final ErrorDefinition RULE_NOT_FOUND =
      new ErrorDefinition("PRICING_RULE_NOT_FOUND", 404, false, "Pricing rule or tariff plan not found");
  public static final ErrorDefinition DUPLICATE_RULE_CODE =
      new ErrorDefinition("RENT_RULE_CODE_EXISTS", 409, false, "Rent pricing rule code already exists");
  public static final ErrorDefinition INVALID_METER_READING =
      new ErrorDefinition("INVALID_METER_READING", 400, false, "End meter reading cannot be less than start reading");

  private static final Set<String> VALID_CHARGE_MODES =
      Set.of("FIXED_MONTHLY", "UNIT_AREA_MONTHLY", "UNIT_AREA_DAILY");
  private static final Set<String> VALID_PAYMENT_CYCLES =
      Set.of("MONTHLY", "QUARTERLY", "SEMI_ANNUAL", "ANNUAL");
  private static final Set<String> VALID_ROUNDING_MODES =
      Set.of("HALF_UP", "DOWN", "CEIL");
  private static final Set<String> VALID_RULE_STATUSES =
      Set.of("ACTIVE", "INACTIVE");
  private static final Set<String> VALID_TARIFF_MODES =
      Set.of("FLAT", "TIERED", "TIME_OF_USE");
  private static final Set<String> VALID_ALLOCATION_METHODS =
      Set.of("DIRECT", "AREA_RATIO", "HEADCOUNT");
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final BigDecimal THIRTY = BigDecimal.valueOf(30);
  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(19);

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public RentAndUtilityRuleService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public RentAndUtilityRuleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(BillingMapper.class),
            List.of("mapper/BillingMapper.xml")),
        idGenerator,
        clock);
  }

  public RentAndUtilityRuleService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  // ---- Rent Pricing Rule DTOs ----

  public record RentPricingRuleView(
      long id, long tenantId, String ruleCode, String ruleName, String chargeMode,
      BigDecimal unitPrice, String currency, String paymentCycle, int cycleMonths,
      int freeRentDays, BigDecimal escalationRatePct, int escalationIntervalMonths,
      BigDecimal lateFeeDailyRatePct, int graceDays, String roundingMode,
      String status, LocalDate effectiveFrom, LocalDate effectiveTo,
      String remark, int version, Instant updatedAt) {}

  public record CreateRentRuleCmd(
      String ruleCode, String ruleName, String chargeMode, BigDecimal unitPrice,
      String currency, String paymentCycle, Integer freeRentDays,
      BigDecimal escalationRatePct, Integer escalationIntervalMonths,
      BigDecimal lateFeeDailyRatePct, Integer graceDays, String roundingMode,
      LocalDate effectiveFrom, LocalDate effectiveTo, String remark) {}

  public record SimulateRentScheduleCmd(
      Long ruleId, String chargeMode, BigDecimal unitPrice, BigDecimal areaSqm,
      String paymentCycle, Integer freeRentDays, BigDecimal escalationRatePct,
      Integer escalationIntervalMonths, BigDecimal lateFeeDailyRatePct,
      Integer graceDays, String roundingMode, LocalDate startDate, LocalDate endDate,
      Integer overdueDays) {}

  public record RentPeriodPreview(
      int periodNo, LocalDate periodStart, LocalDate periodEnd, long days,
      int freeDaysApplied, int escalationStep, BigDecimal monthlyRate,
      BigDecimal grossAmount, BigDecimal freeDiscount, BigDecimal payableAmount,
      String formulaDesc) {}

  public record RentScheduleSimulationResult(
      String chargeMode, String paymentCycle, String roundingMode,
      BigDecimal areaSqm, BigDecimal baseMonthlyRent, int periodCount,
      int totalDays, int totalFreeDaysApplied, BigDecimal totalGrossAmount,
      BigDecimal totalFreeRentDiscount, BigDecimal totalPayableAmount,
      BigDecimal averageMonthlyRent, int overdueDays, int chargeableOverdueDays,
      BigDecimal estimatedLateFee, List<RentPeriodPreview> periods) {}

  // ---- Utility Tariff DTOs ----

  public record TariffTierDetailView(
      int tierNo, BigDecimal thresholdFrom, BigDecimal thresholdTo,
      String timeBucket, BigDecimal unitPrice) {}

  public record UtilityTariffDetailView(
      long id, long tenantId, String tariffCode, String tariffName,
      String utilityType, String pricingMode, String currency, String unitCode,
      int versionNo, String status, Instant effectiveFrom, Instant effectiveTo,
      BigDecimal meterMultiplierDefault, BigDecimal lossFactorPct,
      String allocationMethod, BigDecimal minChargeAmount, String peakHoursDesc,
      String remark, Instant updatedAt, List<TariffTierDetailView> tiers) {}

  public record CreateTariffPolicyCmd(
      String tariffPlanCode, String tariffName, String chargeType, String tariffMode,
      String currency, BigDecimal flatUnitPrice,
      List<BillingService.TariffTierCmd> tiers,
      List<BillingService.TouRateCmd> timeOfUseRates,
      Instant effectiveFrom, Instant effectiveTo,
      BigDecimal meterMultiplierDefault, BigDecimal lossFactorPct,
      String allocationMethod, BigDecimal minChargeAmount,
      String peakHoursDesc, String remark) {}

  public record SimulateUtilityCmd(
      Long tariffPlanId, String utilityType, String pricingMode,
      BigDecimal flatUnitPrice, List<BillingService.TariffTierCmd> tiers,
      List<BillingService.TouRateCmd> timeOfUseRates,
      BigDecimal startReading, BigDecimal endReading, BigDecimal meterMultiplier,
      BigDecimal usageQuantity, BigDecimal lossFactorPct, BigDecimal minChargeAmount,
      BigDecimal peakUsage, BigDecimal flatUsage, BigDecimal valleyUsage) {}

  public record UtilityTraceItem(
      String label, String rangeDesc, BigDecimal usage,
      BigDecimal unitPrice, BigDecimal amount) {}

  public record UtilitySimulationResult(
      Long tariffPlanId, String tariffCode, String utilityType, String pricingMode,
      String unitCode, BigDecimal readingDelta, BigDecimal meterMultiplier,
      BigDecimal rawUsage, BigDecimal lossFactorPct, BigDecimal lossUsage,
      BigDecimal billableUsage, BigDecimal subtotalAmount, BigDecimal minChargeAmount,
      boolean minChargeApplied, BigDecimal totalAmount,
      List<UtilityTraceItem> traceItems, String calculationTraceJson) {}

  // =========================================================================
  // Rent Pricing Rules
  // =========================================================================

  public List<RentPricingRuleView> listRentRules(long tenantId, String status) {
    String normStatus = normalizeOptional(status);
    if (normStatus != null && !VALID_RULE_STATUSES.contains(normStatus)) {
      throw new IllegalArgumentException("Invalid status filter: " + status);
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(BillingMapper.class).listRentPricingRules(tenantId, normStatus)
          .stream()
          .map(RentAndUtilityRuleService::toRentRuleView)
          .toList();
    }
  }

  public RentPricingRuleView createRentRule(long tenantId, CreateRentRuleCmd cmd) throws SQLException {
    if (cmd == null || isBlank(cmd.ruleCode()) || isBlank(cmd.ruleName())) {
      throw new IllegalArgumentException("ruleCode and ruleName are required");
    }
    String ruleCode = cmd.ruleCode().trim().toUpperCase();
    String ruleName = cmd.ruleName().trim();
    String chargeMode = requireEnum(cmd.chargeMode(), VALID_CHARGE_MODES, "chargeMode");
    BigDecimal unitPrice = requireNonNegative(cmd.unitPrice(), "unitPrice");
    String currency = isBlank(cmd.currency()) ? "CNY" : cmd.currency().trim().toUpperCase();
    if (currency.length() != 3) {
      throw new IllegalArgumentException("currency must be 3-letter ISO code");
    }
    String paymentCycle = isBlank(cmd.paymentCycle()) ? "MONTHLY"
        : requireEnum(cmd.paymentCycle(), VALID_PAYMENT_CYCLES, "paymentCycle");
    int freeDays = cmd.freeRentDays() == null ? 0 : cmd.freeRentDays();
    if (freeDays < 0 || freeDays > 365) {
      throw new IllegalArgumentException("freeRentDays must be between 0 and 365");
    }
    BigDecimal escRate = defaultZero(cmd.escalationRatePct());
    if (escRate.signum() < 0 || escRate.compareTo(HUNDRED) > 0) {
      throw new IllegalArgumentException("escalationRatePct must be between 0 and 100");
    }
    int escInterval = cmd.escalationIntervalMonths() == null ? 12 : cmd.escalationIntervalMonths();
    if (escInterval < 0 || escInterval > 120) {
      throw new IllegalArgumentException("escalationIntervalMonths must be between 0 and 120");
    }
    BigDecimal lateFeeRate = defaultZero(cmd.lateFeeDailyRatePct());
    if (lateFeeRate.signum() < 0 || lateFeeRate.compareTo(BigDecimal.TEN) > 0) {
      throw new IllegalArgumentException("lateFeeDailyRatePct must be between 0 and 10");
    }
    int graceDays = cmd.graceDays() == null ? 0 : cmd.graceDays();
    if (graceDays < 0 || graceDays > 90) {
      throw new IllegalArgumentException("graceDays must be between 0 and 90");
    }
    String roundingMode = isBlank(cmd.roundingMode()) ? "HALF_UP"
        : requireEnum(cmd.roundingMode(), VALID_ROUNDING_MODES, "roundingMode");
    LocalDate effFrom = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : LocalDate.now(clock);
    LocalDate effTo = cmd.effectiveTo();
    if (effTo != null && effTo.isBefore(effFrom)) {
      throw new IllegalArgumentException("effectiveTo cannot be before effectiveFrom");
    }
    String remark = isBlank(cmd.remark()) ? null : cmd.remark().trim();

    long ruleId = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        mapper.insertRentPricingRule(
            ruleId, tenantId, ruleCode, ruleName, chargeMode, unitPrice, currency,
            paymentCycle, freeDays, escRate, escInterval, lateFeeRate, graceDays,
            roundingMode, effFrom, effTo, remark, toUtc(now));
        session.commit();
        committed = true;
        return new RentPricingRuleView(
            ruleId, tenantId, ruleCode, ruleName, chargeMode, unitPrice, currency,
            paymentCycle, cycleMonthsOf(paymentCycle), freeDays, escRate, escInterval,
            lateFeeRate, graceDays, roundingMode, "ACTIVE", effFrom, effTo, remark, 0, now);
      } catch (PersistenceException ex) {
        if (ex.getCause() instanceof SQLException sqlEx
            && (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState()))) {
          throw new BusinessException(DUPLICATE_RULE_CODE);
        }
        throw ex;
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public RentPricingRuleView updateRentRuleStatus(
      long tenantId, long ruleId, String targetStatus, int expectedVersion) {
    String nextStatus = requireEnum(targetStatus, VALID_RULE_STATUSES, "status");
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        RentPricingRuleRowEntity existing = mapper.findRentPricingRuleById(tenantId, ruleId);
        if (existing == null) {
          throw new BusinessException(RULE_NOT_FOUND);
        }
        if (mapper.updateRentPricingRuleStatus(tenantId, ruleId, nextStatus, expectedVersion, toUtc(now)) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        RentPricingRuleRowEntity updated = mapper.findRentPricingRuleById(tenantId, ruleId);
        session.commit();
        committed = true;
        return toRentRuleView(updated);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public RentScheduleSimulationResult simulateRentSchedule(long tenantId, SimulateRentScheduleCmd cmd) {
    if (cmd == null || cmd.startDate() == null || cmd.endDate() == null || cmd.endDate().isBefore(cmd.startDate())) {
      throw new IllegalArgumentException("Valid startDate and endDate are required");
    }
    long totalDays = ChronoUnit.DAYS.between(cmd.startDate(), cmd.endDate()) + 1;
    if (totalDays > 3660) {
      throw new IllegalArgumentException("Simulation horizon cannot exceed 10 years (3660 days)");
    }

    String chargeMode;
    BigDecimal unitPrice;
    String paymentCycle;
    int freeRentDays;
    BigDecimal escRatePct;
    int escIntervalMonths;
    BigDecimal lateFeeRatePct;
    int graceDays;
    String roundingModeStr;

    if (cmd.ruleId() != null && cmd.ruleId() > 0) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        RentPricingRuleRowEntity row = session.getMapper(BillingMapper.class)
            .findRentPricingRuleById(tenantId, cmd.ruleId());
        if (row == null) {
          throw new BusinessException(RULE_NOT_FOUND);
        }
        chargeMode = row.getChargeMode();
        unitPrice = row.getUnitPrice();
        paymentCycle = row.getPaymentCycle();
        freeRentDays = cmd.freeRentDays() != null ? cmd.freeRentDays() : safeInt(row.getFreeRentDays(), 0);
        escRatePct = cmd.escalationRatePct() != null ? cmd.escalationRatePct() : defaultZero(row.getEscalationRatePct());
        escIntervalMonths = cmd.escalationIntervalMonths() != null
            ? cmd.escalationIntervalMonths() : safeInt(row.getEscalationIntervalMonths(), 12);
        lateFeeRatePct = cmd.lateFeeDailyRatePct() != null
            ? cmd.lateFeeDailyRatePct() : defaultZero(row.getLateFeeDailyRatePct());
        graceDays = cmd.graceDays() != null ? cmd.graceDays() : safeInt(row.getGraceDays(), 0);
        roundingModeStr = isBlank(cmd.roundingMode()) ? row.getRoundingMode() : cmd.roundingMode().trim().toUpperCase();
      }
    } else {
      chargeMode = requireEnum(cmd.chargeMode(), VALID_CHARGE_MODES, "chargeMode");
      unitPrice = requireNonNegative(cmd.unitPrice(), "unitPrice");
      paymentCycle = isBlank(cmd.paymentCycle()) ? "MONTHLY"
          : requireEnum(cmd.paymentCycle(), VALID_PAYMENT_CYCLES, "paymentCycle");
      freeRentDays = cmd.freeRentDays() == null ? 0 : cmd.freeRentDays();
      escRatePct = defaultZero(cmd.escalationRatePct());
      escIntervalMonths = cmd.escalationIntervalMonths() == null ? 12 : cmd.escalationIntervalMonths();
      lateFeeRatePct = defaultZero(cmd.lateFeeDailyRatePct());
      graceDays = cmd.graceDays() == null ? 0 : cmd.graceDays();
      roundingModeStr = isBlank(cmd.roundingMode()) ? "HALF_UP"
          : requireEnum(cmd.roundingMode(), VALID_ROUNDING_MODES, "roundingMode");
    }

    if (freeRentDays < 0 || graceDays < 0 || escRatePct.signum() < 0 || lateFeeRatePct.signum() < 0) {
      throw new IllegalArgumentException("Simulation parameters cannot be negative");
    }

    BigDecimal areaSqm = (cmd.areaSqm() != null && cmd.areaSqm().signum() > 0) ? cmd.areaSqm() : BigDecimal.ONE;
    if (("UNIT_AREA_MONTHLY".equals(chargeMode) || "UNIT_AREA_DAILY".equals(chargeMode))
        && (cmd.areaSqm() == null || cmd.areaSqm().signum() <= 0)) {
      throw new IllegalArgumentException("areaSqm must be positive for area-based charge modes");
    }

    RoundingMode rm = toRoundingMode(roundingModeStr);
    BigDecimal baseMonthly = switch (chargeMode) {
      case "FIXED_MONTHLY" -> unitPrice;
      case "UNIT_AREA_MONTHLY" -> unitPrice.multiply(areaSqm);
      case "UNIT_AREA_DAILY" -> unitPrice.multiply(areaSqm).multiply(THIRTY);
      default -> throw new IllegalArgumentException("Unsupported chargeMode: " + chargeMode);
    };

    int cycleMonths = cycleMonthsOf(paymentCycle);
    List<RentPeriodPreview> periods = new ArrayList<>();
    LocalDate cursor = cmd.startDate();
    int periodNo = 1;
    int elapsedMonths = 0;
    int remainingFreeDays = freeRentDays;
    int totalFreeApplied = 0;
    BigDecimal totalGross = BigDecimal.ZERO;
    BigDecimal totalDiscount = BigDecimal.ZERO;
    BigDecimal totalPayable = BigDecimal.ZERO;
    BigDecimal escFactorBase = BigDecimal.ONE.add(escRatePct.divide(HUNDRED, 8, RoundingMode.HALF_UP));

    while (!cursor.isAfter(cmd.endDate())) {
      LocalDate naturalEnd = cursor.plusMonths(cycleMonths).minusDays(1);
      LocalDate periodEnd = naturalEnd.isAfter(cmd.endDate()) ? cmd.endDate() : naturalEnd;
      boolean fullCycle = periodEnd.equals(naturalEnd);
      long days = ChronoUnit.DAYS.between(cursor, periodEnd) + 1;

      int step = (escIntervalMonths > 0 && escRatePct.signum() > 0)
          ? elapsedMonths / escIntervalMonths : 0;
      BigDecimal stepFactor = step > 0 ? escFactorBase.pow(step) : BigDecimal.ONE;
      BigDecimal monthlyRate = baseMonthly.multiply(stepFactor).setScale(2, rm);

      BigDecimal grossRaw;
      String formula;
      if (fullCycle) {
        grossRaw = baseMonthly.multiply(stepFactor).multiply(BigDecimal.valueOf(cycleMonths));
        formula = step > 0
            ? String.format("基础月租 %s × (1+%s%%)^%d × %d月", baseMonthly.setScale(2, rm), escRatePct.stripTrailingZeros().toPlainString(), step, cycleMonths)
            : String.format("基础月租 %s × %d月", baseMonthly.setScale(2, rm), cycleMonths);
      } else {
        grossRaw = baseMonthly.multiply(stepFactor)
            .multiply(BigDecimal.valueOf(days))
            .divide(THIRTY, 8, RoundingMode.HALF_UP);
        formula = String.format("折算尾期：月租 %s × %d天/30", monthlyRate, days);
      }
      BigDecimal gross = grossRaw.setScale(2, rm);

      int appliedFree = Math.min(remainingFreeDays, (int) days);
      remainingFreeDays -= appliedFree;
      totalFreeApplied += appliedFree;

      BigDecimal discount;
      if (appliedFree <= 0) {
        discount = BigDecimal.ZERO.setScale(2, rm);
      } else if (appliedFree >= days) {
        discount = gross;
        formula += "；全期免租";
      } else {
        BigDecimal dailyRate = baseMonthly.multiply(stepFactor).divide(THIRTY, 8, RoundingMode.HALF_UP);
        discount = dailyRate.multiply(BigDecimal.valueOf(appliedFree)).min(gross).setScale(2, rm);
        formula += String.format("；扣减免租 %d天", appliedFree);
      }

      BigDecimal payable = gross.subtract(discount).max(BigDecimal.ZERO).setScale(2, rm);
      periods.add(new RentPeriodPreview(
          periodNo++, cursor, periodEnd, days, appliedFree, step,
          monthlyRate, gross, discount, payable, formula));
      totalGross = totalGross.add(gross);
      totalDiscount = totalDiscount.add(discount);
      totalPayable = totalPayable.add(payable);

      cursor = periodEnd.plusDays(1);
      elapsedMonths += cycleMonths;
    }

    BigDecimal avgMonthly = totalDays > 0
        ? totalPayable.multiply(THIRTY).divide(BigDecimal.valueOf(totalDays), 2, rm)
        : BigDecimal.ZERO;

    int overdueDays = cmd.overdueDays() == null ? 0 : Math.max(0, cmd.overdueDays());
    int chargeableOverdue = Math.max(0, overdueDays - graceDays);
    BigDecimal overdueBase = periods.isEmpty() ? BigDecimal.ZERO
        : (periods.get(0).payableAmount().signum() > 0 ? periods.get(0).payableAmount() : totalPayable);
    BigDecimal estLateFee = (chargeableOverdue > 0 && lateFeeRatePct.signum() > 0)
        ? overdueBase.multiply(lateFeeRatePct.divide(HUNDRED, 8, RoundingMode.HALF_UP))
            .multiply(BigDecimal.valueOf(chargeableOverdue))
            .setScale(2, rm)
        : BigDecimal.ZERO.setScale(2, rm);

    return new RentScheduleSimulationResult(
        chargeMode, paymentCycle, roundingModeStr, areaSqm.setScale(2, RoundingMode.HALF_UP),
        baseMonthly.setScale(2, rm), periods.size(), (int) totalDays, totalFreeApplied,
        totalGross.setScale(2, rm), totalDiscount.setScale(2, rm), totalPayable.setScale(2, rm),
        avgMonthly, overdueDays, chargeableOverdue, estLateFee, periods);
  }

  // =========================================================================
  // Utility Tariff Plans & Policies
  // =========================================================================

  public List<UtilityTariffDetailView> listTariffPlans(long tenantId, String utilityType, String status) {
    String normType = normalizeOptional(utilityType);
    String normStatus = normalizeOptional(status);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      BillingMapper mapper = session.getMapper(BillingMapper.class);
      List<UtilityTariffPlanRowEntity> plans = mapper.listUtilityTariffPlans(tenantId, normType, normStatus);
      if (plans.isEmpty()) {
        return List.of();
      }
      List<Long> planIds = plans.stream().map(UtilityTariffPlanRowEntity::getId).toList();
      List<UtilityTariffTierRowEntity> allTiers = mapper.listUtilityTariffTiersByPlanIds(tenantId, planIds);
      Map<Long, List<TariffTierDetailView>> tiersByPlan = new HashMap<>();
      for (UtilityTariffTierRowEntity t : allTiers) {
        if (t.getTariffPlanId() == null) continue;
        tiersByPlan.computeIfAbsent(t.getTariffPlanId(), k -> new ArrayList<>())
            .add(new TariffTierDetailView(
                safeInt(t.getTierNo(), 0),
                defaultZero(t.getThresholdFrom()),
                t.getThresholdTo(),
                t.getTimeBucket(),
                defaultZero(t.getUnitPrice())));
      }
      return plans.stream()
          .map(p -> toTariffDetailView(p, tiersByPlan.getOrDefault(p.getId(), List.of())))
          .toList();
    }
  }

  public UtilityTariffDetailView createTariffPlanWithPolicy(long tenantId, CreateTariffPolicyCmd cmd)
      throws SQLException {
    if (cmd == null || isBlank(cmd.tariffPlanCode()) || isBlank(cmd.chargeType()) || isBlank(cmd.tariffMode())) {
      throw new IllegalArgumentException("tariffPlanCode, chargeType, and tariffMode are required");
    }
    String code = cmd.tariffPlanCode().trim().toUpperCase();
    String name = isBlank(cmd.tariffName()) ? code : cmd.tariffName().trim();
    String utilityType = cmd.chargeType().trim().toUpperCase();
    String pricingMode = requireEnum(cmd.tariffMode(), VALID_TARIFF_MODES, "tariffMode");
    String currency = isBlank(cmd.currency()) ? "CNY" : cmd.currency().trim().toUpperCase();
    if (currency.length() != 3) {
      throw new IllegalArgumentException("currency must be 3-letter ISO code");
    }
    String unitCode = utilityType.contains("WATER") || utilityType.contains("GAS") ? "M3" : "KWH";
    BigDecimal multiplier = (cmd.meterMultiplierDefault() != null && cmd.meterMultiplierDefault().signum() > 0)
        ? cmd.meterMultiplierDefault() : BigDecimal.ONE;
    BigDecimal lossPct = defaultZero(cmd.lossFactorPct());
    if (lossPct.signum() < 0 || lossPct.compareTo(BigDecimal.valueOf(50)) > 0) {
      throw new IllegalArgumentException("lossFactorPct must be between 0 and 50");
    }
    String allocMethod = isBlank(cmd.allocationMethod()) ? "DIRECT"
        : requireEnum(cmd.allocationMethod(), VALID_ALLOCATION_METHODS, "allocationMethod");
    BigDecimal minCharge = requireNonNegative(defaultZero(cmd.minChargeAmount()), "minChargeAmount");
    String peakHoursDesc = isBlank(cmd.peakHoursDesc()) ? null : cmd.peakHoursDesc().trim();
    String remark = isBlank(cmd.remark()) ? null : cmd.remark().trim();
    Instant now = clock.instant();
    Instant effFrom = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : now;
    if (cmd.effectiveTo() != null && !effFrom.isBefore(cmd.effectiveTo())) {
      throw new IllegalArgumentException("effectiveTo must be after effectiveFrom");
    }

    // Strict mode validation before touching DB
    if ("FLAT".equals(pricingMode)) {
      requireNonNegative(cmd.flatUnitPrice(), "flatUnitPrice");
    } else if ("TIERED".equals(pricingMode)) {
      validateTierCmds(cmd.tiers());
    } else if ("TIME_OF_USE".equals(pricingMode)) {
      validateTouCmds(cmd.timeOfUseRates());
    }

    for (int attempt = 0; attempt < 3; attempt++) {
      long planId = idGenerator.getAsLong();
      List<TariffTierDetailView> savedTiers = new ArrayList<>();
      try (SqlSession session = sqlSessionFactory.openSession(false)) {
        boolean committed = false;
        try {
          BillingMapper mapper = session.getMapper(BillingMapper.class);
          int nextVer = mapper.nextUtilityTariffPlanVersion(tenantId, code);
          mapper.insertUtilityTariffPlan(
              planId, tenantId, code, name, utilityType, pricingMode, currency, unitCode, nextVer,
              toUtc(effFrom), cmd.effectiveTo() == null ? null : toUtc(cmd.effectiveTo()), toUtc(now));

          if ("TIERED".equals(pricingMode)) {
            BigDecimal prevBound = BigDecimal.ZERO;
            int idx = 1;
            for (BillingService.TariffTierCmd t : cmd.tiers()) {
              mapper.insertUtilityTariffTier(
                  idGenerator.getAsLong(), tenantId, planId, idx, prevBound, t.upperBound(), null, t.unitPrice());
              savedTiers.add(new TariffTierDetailView(idx, prevBound, t.upperBound(), null, t.unitPrice()));
              prevBound = t.upperBound() != null ? t.upperBound() : prevBound;
              idx++;
            }
          } else if ("TIME_OF_USE".equals(pricingMode)) {
            int idx = 1;
            for (BillingService.TouRateCmd rate : cmd.timeOfUseRates()) {
              String bucket = rate.periodCode().trim().toUpperCase();
              mapper.insertUtilityTariffTier(
                  idGenerator.getAsLong(), tenantId, planId, idx, BigDecimal.ZERO, null, bucket, rate.unitPrice());
              savedTiers.add(new TariffTierDetailView(idx, BigDecimal.ZERO, null, bucket, rate.unitPrice()));
              idx++;
            }
          } else {
            mapper.insertUtilityTariffTier(
                idGenerator.getAsLong(), tenantId, planId, 1, BigDecimal.ZERO, null, "FLAT", cmd.flatUnitPrice());
            savedTiers.add(new TariffTierDetailView(1, BigDecimal.ZERO, null, "FLAT", cmd.flatUnitPrice()));
          }

          mapper.insertUtilityTariffPolicyExt(
              planId, tenantId, multiplier, lossPct, allocMethod, minCharge, peakHoursDesc, remark, toUtc(now));

          session.commit();
          committed = true;
          return new UtilityTariffDetailView(
              planId, tenantId, code, name, utilityType, pricingMode, currency, unitCode, nextVer,
              "ACTIVE", effFrom, cmd.effectiveTo(), multiplier, lossPct, allocMethod, minCharge,
              peakHoursDesc, remark, now, savedTiers);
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

  public UtilityTariffDetailView updateTariffPlanStatus(
      long tenantId, long tariffPlanId, String targetStatus, String expectedStatus) {
    String next = requireEnum(targetStatus, VALID_RULE_STATUSES, "status");
    String exp = requireEnum(expectedStatus, VALID_RULE_STATUSES, "expectedStatus");
    Instant now = clock.instant();
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      boolean committed = false;
      try {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        UtilityTariffPlanRowEntity existing = mapper.findUtilityTariffPlanById(tenantId, tariffPlanId);
        if (existing == null) {
          throw new BusinessException(RULE_NOT_FOUND);
        }
        if (mapper.updateUtilityTariffPlanStatus(tenantId, tariffPlanId, next, exp, toUtc(now)) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        UtilityTariffPlanRowEntity updated = mapper.findUtilityTariffPlanById(tenantId, tariffPlanId);
        List<TariffTierDetailView> tiers = mapper.listUtilityTariffTiers(tenantId, tariffPlanId).stream()
            .map(t -> new TariffTierDetailView(
                safeInt(t.getTierNo(), 0), defaultZero(t.getThresholdFrom()),
                t.getThresholdTo(), t.getTimeBucket(), defaultZero(t.getUnitPrice())))
            .toList();
        session.commit();
        committed = true;
        return toTariffDetailView(updated, tiers);
      } finally {
        if (!committed) {
          session.rollback();
        }
      }
    }
  }

  public UtilitySimulationResult simulateUtilityCharge(long tenantId, SimulateUtilityCmd cmd) {
    if (cmd == null) {
      throw new IllegalArgumentException("Simulation payload is required");
    }
    Long tariffPlanId = cmd.tariffPlanId();
    String tariffCode = "INLINE_DRAFT";
    String utilityType;
    String pricingMode;
    String unitCode;
    BigDecimal multiplier;
    BigDecimal lossPct;
    BigDecimal minCharge;
    List<TariffTierDetailView> tiers = new ArrayList<>();

    if (tariffPlanId != null && tariffPlanId > 0) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        BillingMapper mapper = session.getMapper(BillingMapper.class);
        UtilityTariffPlanRowEntity row = mapper.findUtilityTariffPlanById(tenantId, tariffPlanId);
        if (row == null) {
          throw new BusinessException(RULE_NOT_FOUND);
        }
        tariffCode = row.getTariffCode();
        utilityType = row.getUtilityType();
        pricingMode = row.getPricingMode();
        unitCode = row.getUnitCode();
        multiplier = cmd.meterMultiplier() != null && cmd.meterMultiplier().signum() > 0
            ? cmd.meterMultiplier()
            : (row.getMeterMultiplierDefault() != null ? row.getMeterMultiplierDefault() : BigDecimal.ONE);
        lossPct = cmd.lossFactorPct() != null ? cmd.lossFactorPct() : defaultZero(row.getLossFactorPct());
        minCharge = cmd.minChargeAmount() != null ? cmd.minChargeAmount() : defaultZero(row.getMinChargeAmount());
        for (UtilityTariffTierRowEntity t : mapper.listUtilityTariffTiers(tenantId, tariffPlanId)) {
          tiers.add(new TariffTierDetailView(
              safeInt(t.getTierNo(), 0), defaultZero(t.getThresholdFrom()),
              t.getThresholdTo(), t.getTimeBucket(), defaultZero(t.getUnitPrice())));
        }
      }
    } else {
      utilityType = isBlank(cmd.utilityType()) ? "ELECTRICITY" : cmd.utilityType().trim().toUpperCase();
      pricingMode = requireEnum(cmd.pricingMode(), VALID_TARIFF_MODES, "pricingMode");
      unitCode = utilityType.contains("WATER") || utilityType.contains("GAS") ? "M3" : "KWH";
      multiplier = (cmd.meterMultiplier() != null && cmd.meterMultiplier().signum() > 0)
          ? cmd.meterMultiplier() : BigDecimal.ONE;
      lossPct = defaultZero(cmd.lossFactorPct());
      minCharge = defaultZero(cmd.minChargeAmount());
      if ("FLAT".equals(pricingMode)) {
        BigDecimal price = requireNonNegative(cmd.flatUnitPrice(), "flatUnitPrice");
        tiers.add(new TariffTierDetailView(1, BigDecimal.ZERO, null, "FLAT", price));
      } else if ("TIERED".equals(pricingMode)) {
        validateTierCmds(cmd.tiers());
        BigDecimal prev = BigDecimal.ZERO;
        int idx = 1;
        for (BillingService.TariffTierCmd t : cmd.tiers()) {
          tiers.add(new TariffTierDetailView(idx++, prev, t.upperBound(), null, t.unitPrice()));
          prev = t.upperBound() != null ? t.upperBound() : prev;
        }
      } else {
        validateTouCmds(cmd.timeOfUseRates());
        int idx = 1;
        for (BillingService.TouRateCmd r : cmd.timeOfUseRates()) {
          tiers.add(new TariffTierDetailView(idx++, BigDecimal.ZERO, null, r.periodCode().trim().toUpperCase(), r.unitPrice()));
        }
      }
    }

    if (lossPct.signum() < 0 || lossPct.compareTo(BigDecimal.valueOf(50)) > 0) {
      throw new IllegalArgumentException("lossFactorPct must be between 0 and 50");
    }
    if (minCharge.signum() < 0) {
      throw new IllegalArgumentException("minChargeAmount cannot be negative");
    }
    BigDecimal lossMultiplier = BigDecimal.ONE.add(lossPct.divide(HUNDRED, 8, RoundingMode.HALF_UP));
    List<UtilityTraceItem> traceItems = new ArrayList<>();
    BigDecimal readingDelta = null;
    BigDecimal rawUsage;
    BigDecimal billableUsage;
    BigDecimal subtotal = BigDecimal.ZERO;

    if ("TIME_OF_USE".equals(pricingMode)) {
      BigDecimal peak = requireNonNegative(defaultZero(cmd.peakUsage()), "peakUsage");
      BigDecimal flat = requireNonNegative(defaultZero(cmd.flatUsage()), "flatUsage");
      BigDecimal valley = requireNonNegative(defaultZero(cmd.valleyUsage()), "valleyUsage");
      rawUsage = peak.add(flat).add(valley).multiply(multiplier).setScale(4, RoundingMode.HALF_UP);
      billableUsage = rawUsage.multiply(lossMultiplier).setScale(4, RoundingMode.HALF_UP);
      Map<String, BigDecimal> bucketRaw = Map.of("PEAK", peak, "FLAT", flat, "VALLEY", valley);
      for (TariffTierDetailView tier : tiers) {
        String bucket = tier.timeBucket() != null ? tier.timeBucket().trim().toUpperCase() : "FLAT";
        BigDecimal bRaw = bucketRaw.getOrDefault(bucket, BigDecimal.ZERO);
        BigDecimal bBillable = bRaw.multiply(multiplier).multiply(lossMultiplier).setScale(4, RoundingMode.HALF_UP);
        BigDecimal bAmount = bBillable.multiply(tier.unitPrice()).setScale(2, RoundingMode.HALF_UP);
        subtotal = subtotal.add(bAmount);
        String label = switch (bucket) {
          case "PEAK" -> "峰时段";
          case "VALLEY" -> "谷时段";
          case "FLAT" -> "平时段";
          default -> bucket;
        };
        traceItems.add(new UtilityTraceItem(label, bucket, bBillable, tier.unitPrice(), bAmount));
      }
    } else {
      if (cmd.startReading() != null && cmd.endReading() != null) {
        if (cmd.endReading().compareTo(cmd.startReading()) < 0) {
          throw new BusinessException(INVALID_METER_READING);
        }
        readingDelta = cmd.endReading().subtract(cmd.startReading()).setScale(4, RoundingMode.HALF_UP);
        rawUsage = readingDelta.multiply(multiplier).setScale(4, RoundingMode.HALF_UP);
      } else {
        rawUsage = requireNonNegative(defaultZero(cmd.usageQuantity()), "usageQuantity")
            .multiply(multiplier).setScale(4, RoundingMode.HALF_UP);
      }
      billableUsage = rawUsage.multiply(lossMultiplier).setScale(4, RoundingMode.HALF_UP);

      if ("FLAT".equals(pricingMode)) {
        BigDecimal unitPrice = tiers.isEmpty() ? BigDecimal.ZERO : tiers.get(0).unitPrice();
        BigDecimal amt = billableUsage.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
        subtotal = amt;
        traceItems.add(new UtilityTraceItem("单一平价", "全量", billableUsage, unitPrice, amt));
      } else {
        BigDecimal prev = BigDecimal.ZERO;
        for (TariffTierDetailView tier : tiers) {
          BigDecimal upper = tier.thresholdTo();
          BigDecimal seg = upper == null
              ? billableUsage.subtract(prev).max(BigDecimal.ZERO)
              : billableUsage.min(upper).subtract(prev).max(BigDecimal.ZERO);
          BigDecimal segAmount = seg.multiply(tier.unitPrice()).setScale(2, RoundingMode.HALF_UP);
          subtotal = subtotal.add(segAmount);
          String range = upper == null
              ? prev.stripTrailingZeros().toPlainString() + "+ " + unitCode
              : prev.stripTrailingZeros().toPlainString() + "~" + upper.stripTrailingZeros().toPlainString() + " " + unitCode;
          traceItems.add(new UtilityTraceItem("第" + tier.tierNo() + "阶梯", range, seg.setScale(4, RoundingMode.HALF_UP), tier.unitPrice(), segAmount));
          if (upper == null || billableUsage.compareTo(upper) <= 0) {
            break;
          }
          prev = upper;
        }
      }
    }

    BigDecimal lossUsage = billableUsage.subtract(rawUsage).setScale(4, RoundingMode.HALF_UP);
    BigDecimal normalizedSubtotal = subtotal.setScale(2, RoundingMode.HALF_UP);
    BigDecimal normalizedMin = minCharge.setScale(2, RoundingMode.HALF_UP);
    boolean minApplied = normalizedSubtotal.compareTo(normalizedMin) < 0;
    BigDecimal total = minApplied ? normalizedMin : normalizedSubtotal;

    String traceJson = buildTraceJson(
        tariffCode, pricingMode, unitCode, rawUsage, lossPct, billableUsage, normalizedSubtotal, minApplied, total, traceItems);
    return new UtilitySimulationResult(
        tariffPlanId, tariffCode, utilityType, pricingMode, unitCode, readingDelta,
        multiplier, rawUsage, lossPct, lossUsage, billableUsage, normalizedSubtotal,
        normalizedMin, minApplied, total, traceItems, traceJson);
  }

  // ---- Helpers ----

  private static void validateTierCmds(List<BillingService.TariffTierCmd> tiers) {
    if (tiers == null || tiers.isEmpty()) {
      throw new IllegalArgumentException("TIERED tariff requires at least one tier");
    }
    BigDecimal prev = BigDecimal.ZERO;
    for (int i = 0; i < tiers.size(); i++) {
      BillingService.TariffTierCmd t = tiers.get(i);
      requireNonNegative(t.unitPrice(), "tier.unitPrice");
      if (t.upperBound() != null && t.upperBound().compareTo(prev) <= 0) {
        throw new IllegalArgumentException("Tier upper bounds must strictly increase");
      }
      if (t.upperBound() == null && i < tiers.size() - 1) {
        throw new IllegalArgumentException("Only the final tier may be open-ended");
      }
      prev = t.upperBound() != null ? t.upperBound() : prev;
    }
    if (tiers.get(tiers.size() - 1).upperBound() != null) {
      throw new IllegalArgumentException("Final tier upperBound must be null (open-ended)");
    }
  }

  private static void validateTouCmds(List<BillingService.TouRateCmd> rates) {
    if (rates == null || rates.isEmpty()) {
      throw new IllegalArgumentException("TIME_OF_USE tariff requires at least one bucket rate");
    }
    Set<String> seen = new HashSet<>();
    for (BillingService.TouRateCmd r : rates) {
      if (isBlank(r.periodCode())) {
        throw new IllegalArgumentException("TOU periodCode is required");
      }
      String bucket = r.periodCode().trim().toUpperCase();
      if (!seen.add(bucket)) {
        throw new IllegalArgumentException("Duplicate TOU bucket: " + bucket);
      }
      requireNonNegative(r.unitPrice(), "tou.unitPrice");
    }
  }

  private static String buildTraceJson(
      String tariffCode, String pricingMode, String unitCode, BigDecimal rawUsage,
      BigDecimal lossPct, BigDecimal billableUsage, BigDecimal subtotal,
      boolean minApplied, BigDecimal total, List<UtilityTraceItem> items) {
    StringBuilder sb = new StringBuilder();
    sb.append("{\"tariffCode\":\"").append(escapeJson(tariffCode))
        .append("\",\"pricingMode\":\"").append(escapeJson(pricingMode))
        .append("\",\"unitCode\":\"").append(escapeJson(unitCode))
        .append("\",\"rawUsage\":\"").append(rawUsage.toPlainString())
        .append("\",\"lossFactorPct\":\"").append(lossPct.toPlainString())
        .append("\",\"billableUsage\":\"").append(billableUsage.toPlainString())
        .append("\",\"subtotal\":\"").append(subtotal.toPlainString())
        .append("\",\"minChargeApplied\":").append(minApplied)
        .append(",\"total\":\"").append(total.toPlainString())
        .append("\",\"items\":[");
    for (int i = 0; i < items.size(); i++) {
      UtilityTraceItem it = items.get(i);
      if (i > 0) sb.append(',');
      sb.append("{\"label\":\"").append(escapeJson(it.label()))
          .append("\",\"range\":\"").append(escapeJson(it.rangeDesc()))
          .append("\",\"usage\":\"").append(it.usage().toPlainString())
          .append("\",\"unitPrice\":\"").append(it.unitPrice().toPlainString())
          .append("\",\"amount\":\"").append(it.amount().toPlainString()).append("\"}");
    }
    sb.append("]}");
    return sb.toString();
  }

  private static RentPricingRuleView toRentRuleView(RentPricingRuleRowEntity r) {
    return new RentPricingRuleView(
        r.getId(), r.getTenantId(), r.getRuleCode(), r.getRuleName(), r.getChargeMode(),
        r.getUnitPrice(), r.getCurrency(), r.getPaymentCycle(), cycleMonthsOf(r.getPaymentCycle()),
        safeInt(r.getFreeRentDays(), 0), defaultZero(r.getEscalationRatePct()),
        safeInt(r.getEscalationIntervalMonths(), 12), defaultZero(r.getLateFeeDailyRatePct()),
        safeInt(r.getGraceDays(), 0), r.getRoundingMode(), r.getStatus(),
        r.getEffectiveFrom(), r.getEffectiveTo(), r.getRemark(),
        safeInt(r.getVersion(), 0), toInstant(r.getUpdatedAt()));
  }

  private static UtilityTariffDetailView toTariffDetailView(
      UtilityTariffPlanRowEntity p, List<TariffTierDetailView> tiers) {
    return new UtilityTariffDetailView(
        p.getId(), p.getTenantId(), p.getTariffCode(), p.getTariffName(),
        p.getUtilityType(), p.getPricingMode(), p.getCurrency(), p.getUnitCode(),
        safeInt(p.getVersionNo(), 1), p.getStatus(),
        toInstant(p.getEffectiveFrom()), toInstant(p.getEffectiveTo()),
        p.getMeterMultiplierDefault() != null ? p.getMeterMultiplierDefault() : BigDecimal.ONE,
        defaultZero(p.getLossFactorPct()),
        p.getAllocationMethod() != null ? p.getAllocationMethod() : "DIRECT",
        defaultZero(p.getMinChargeAmount()),
        p.getPeakHoursDesc(), p.getRemark(), toInstant(p.getUpdatedAt()), tiers);
  }

  private static int cycleMonthsOf(String cycle) {
    return switch (cycle) {
      case "MONTHLY" -> 1;
      case "QUARTERLY" -> 3;
      case "SEMI_ANNUAL" -> 6;
      case "ANNUAL" -> 12;
      default -> 1;
    };
  }

  private static RoundingMode toRoundingMode(String mode) {
    return switch (mode) {
      case "DOWN" -> RoundingMode.DOWN;
      case "CEIL" -> RoundingMode.CEILING;
      default -> RoundingMode.HALF_UP;
    };
  }

  private static String requireEnum(String raw, Set<String> allowed, String fieldName) {
    if (isBlank(raw)) {
      throw new IllegalArgumentException(fieldName + " is required");
    }
    String norm = raw.trim().toUpperCase();
    if (!allowed.contains(norm)) {
      throw new IllegalArgumentException("Invalid " + fieldName + ": " + raw);
    }
    return norm;
  }

  private static BigDecimal requireNonNegative(BigDecimal value, String fieldName) {
    if (value == null || value.signum() < 0) {
      throw new IllegalArgumentException(fieldName + " must be non-negative");
    }
    return value;
  }

  private static BigDecimal defaultZero(BigDecimal v) {
    return v == null ? BigDecimal.ZERO : v;
  }

  private static int safeInt(Integer v, int fallback) {
    return v == null ? fallback : v;
  }

  private static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  private static String normalizeOptional(String s) {
    return isBlank(s) ? null : s.trim().toUpperCase();
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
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

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }
}
