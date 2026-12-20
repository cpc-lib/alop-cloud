package com.company.alop.billing.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Billing service (BIL-001: bill + traceable bill_item generation & issuance).
 */
public class BillingService {

  private final DataSource dataSource;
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
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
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
    BigDecimal totalOriginal = BigDecimal.ZERO;
    BigDecimal totalPayable = BigDecimal.ZERO;
    for (BillItemCmd item : items) {
      BigDecimal orig = item.quantity().multiply(item.unitPrice()).setScale(2, RoundingMode.HALF_UP);
      BigDecimal disc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
      totalOriginal = totalOriginal.add(orig);
      totalPayable = totalPayable.add(orig.subtract(disc));
    }

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO bill (id, tenant_id, bill_no, agreement_id, customer_id, period_start, period_end, "
                + "original_amount, adjustment_amount, payable_amount, due_date, status, version) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 'DRAFT', 0)")) {
          ps.setLong(1, billId);
          ps.setLong(2, tenantId);
          ps.setString(3, billNo.trim());
          ps.setLong(4, agreementId);
          ps.setLong(5, customerId);
          ps.setTimestamp(6, Timestamp.from(periodStart));
          ps.setTimestamp(7, Timestamp.from(periodEnd));
          ps.setBigDecimal(8, totalOriginal);
          ps.setBigDecimal(9, totalPayable);
          ps.setDate(10, Date.valueOf(dueDate));
          ps.executeUpdate();
        }
        for (BillItemCmd item : items) {
          BigDecimal orig = item.quantity().multiply(item.unitPrice()).setScale(2, RoundingMode.HALF_UP);
          BigDecimal disc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
          BigDecimal fin = orig.subtract(disc);
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO bill_item (id, tenant_id, bill_id, charge_type, description, quantity, unit_price, "
                  + "original_amount, discount_amount, final_amount, source_rule_id, calculation_trace) "
                  + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, billId);
            ps.setString(4, item.chargeType());
            ps.setString(5, item.description());
            ps.setBigDecimal(6, item.quantity());
            ps.setBigDecimal(7, item.unitPrice());
            ps.setBigDecimal(8, orig);
            ps.setBigDecimal(9, disc);
            ps.setBigDecimal(10, fin);
            ps.setLong(11, item.sourceRuleId());
            ps.setString(12, item.calculationTraceJson() != null ? item.calculationTraceJson() : "{}");
            ps.executeUpdate();
          }
        }
        conn.commit();
        committed = true;
        return new BillRecord(billId, tenantId, billNo.trim(), agreementId, customerId, totalPayable, dueDate, "DRAFT", 0);
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  public void issueBill(long tenantId, long billId, int expectedVersion) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE bill SET status = 'ISSUED', issued_at = ?, version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, billId);
          ps.setInt(4, expectedVersion);
          if (ps.executeUpdate() != 1) {
            conn.rollback();
            rolledBack = true;
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueueBillIssued(conn, tenantId, billId, expectedVersion + 1, now);
        }
        conn.commit();
        committed = true;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private void enqueueBillIssued(
      Connection conn, long tenantId, long billId, long aggregateVersion, Instant now) throws SQLException {
    String billNo;
    long agreementId;
    long customerId;
    LocalDate dueDate;
    BigDecimal payableAmount;
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT bill_no, agreement_id, customer_id, due_date, payable_amount "
            + "FROM bill WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, billId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(BILLING_NOT_FOUND);
        }
        billNo = rs.getString("bill_no");
        agreementId = rs.getLong("agreement_id");
        customerId = rs.getLong("customer_id");
        dueDate = rs.getDate("due_date").toLocalDate();
        payableAmount = rs.getBigDecimal("payable_amount");
      }
    }
    String chargeType = "RENT";
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT charge_type FROM bill_item WHERE tenant_id = ? AND bill_id = ? ORDER BY id ASC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, billId);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          String ct = rs.getString("charge_type");
          if (ct != null && !ct.isBlank()) chargeType = ct.trim().toUpperCase();
        }
      }
    }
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
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-billing", evt);
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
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
    List<DuePlanItem> candidates = new java.util.ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT p.tenant_id, p.agreement_id, i.id, i.source_rule_id, i.charge_type, "
                 + "i.period_start, i.period_end, i.due_date, i.planned_amount, i.calculation_trace "
                 + "FROM billing_plan_item i "
                 + "JOIN billing_plan p ON p.tenant_id = i.tenant_id AND p.id = i.billing_plan_id "
                 + "WHERE i.due_date <= ? AND p.status = 'ACTIVE' "
                 + "ORDER BY i.due_date ASC, i.id ASC LIMIT ?")) {
      ps.setDate(1, Date.valueOf(cutoff));
      ps.setInt(2, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new DuePlanItem(
              rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getString(5),
              rs.getTimestamp(6).toInstant(), rs.getTimestamp(7).toInstant(),
              rs.getDate(8).toLocalDate(), rs.getBigDecimal(9), rs.getString(10)));
        }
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
      } catch (SQLException ex) {
        if (ex.getErrorCode() == 1062 || "23505".equals(ex.getSQLState())) {
          // Concurrent replica already created this deterministic bill_no.
          continue;
        }
        throw ex;
      }
    }
    return created;
  }

  private boolean billNoExists(long tenantId, String billNo) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT 1 FROM bill WHERE tenant_id = ? AND bill_no = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, billNo);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private long findLastAgreementCustomerId(long tenantId, long agreementId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT customer_id FROM bill WHERE tenant_id = ? AND agreement_id = ? ORDER BY id DESC LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong(1) : 0L;
      }
    }
  }

  public Optional<BillRecord> findBill(long tenantId, long billId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, bill_no, agreement_id, customer_id, payable_amount, due_date, status, version "
                 + "FROM bill WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, billId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(new BillRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("bill_no"),
            rs.getLong("agreement_id"), rs.getLong("customer_id"), rs.getBigDecimal("payable_amount"),
            rs.getDate("due_date").toLocalDate(), rs.getString("status"), rs.getInt("version")))
            : Optional.empty();
      }
    }
  }

  public MaterializePlanResult materializeBillingRules(
      long tenantId, long agreementId, int agreementSnapshotVersion, boolean forceRebuild) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        Long existingPlanId = null;
        String existingStatus = null;
        try (PreparedStatement sel = conn.prepareStatement(
            "SELECT id, status FROM billing_plan WHERE tenant_id = ? AND agreement_id = ? AND plan_version = ?")) {
          sel.setLong(1, tenantId);
          sel.setLong(2, agreementId);
          sel.setInt(3, agreementSnapshotVersion);
          try (ResultSet rs = sel.executeQuery()) {
            if (rs.next()) {
              existingPlanId = rs.getLong("id");
              existingStatus = rs.getString("status");
            }
          }
        }
        if (existingPlanId != null && !forceRebuild) {
          int existingCount = 0;
          try (PreparedStatement cnt = conn.prepareStatement(
              "SELECT COUNT(*) FROM billing_plan_item WHERE tenant_id = ? AND billing_plan_id = ?")) {
            cnt.setLong(1, tenantId);
            cnt.setLong(2, existingPlanId);
            try (ResultSet rs = cnt.executeQuery()) {
              if (rs.next()) existingCount = rs.getInt(1);
            }
          }
          conn.rollback();
          return new MaterializePlanResult(
              existingPlanId, agreementId, agreementSnapshotVersion, existingCount, existingStatus);
        }

        int ruleCount = 0;
        long planId = existingPlanId != null ? existingPlanId : idGenerator.getAsLong();
        if (existingPlanId == null) {
          try (PreparedStatement insPlan = conn.prepareStatement(
              "INSERT INTO billing_plan (id, tenant_id, agreement_id, plan_version, status, generated_at) "
                  + "VALUES (?, ?, ?, ?, 'ACTIVE', ?)")) {
            insPlan.setLong(1, planId);
            insPlan.setLong(2, tenantId);
            insPlan.setLong(3, agreementId);
            insPlan.setInt(4, agreementSnapshotVersion);
            insPlan.setTimestamp(5, Timestamp.from(now));
            insPlan.executeUpdate();
          }
        } else {
          try (PreparedStatement del = conn.prepareStatement(
              "DELETE FROM billing_plan_item WHERE tenant_id = ? AND billing_plan_id = ?")) {
            del.setLong(1, tenantId);
            del.setLong(2, planId);
            del.executeUpdate();
          }
        }

        try (PreparedStatement rulesPs = conn.prepareStatement(
            "SELECT id, charge_type, start_date, end_date, unit_price, quantity FROM billing_rule "
                + "WHERE tenant_id = ? AND agreement_id = ? AND status = 'ACTIVE' ORDER BY priority ASC, id ASC")) {
          rulesPs.setLong(1, tenantId);
          rulesPs.setLong(2, agreementId);
          try (ResultSet rs = rulesPs.executeQuery()) {
            while (rs.next()) {
              long ruleId = rs.getLong("id");
              String chargeType = rs.getString("charge_type");
              LocalDate startDate = rs.getDate("start_date").toLocalDate();
              LocalDate endDate = rs.getDate("end_date").toLocalDate();
              BigDecimal planned = rs.getBigDecimal("unit_price").multiply(rs.getBigDecimal("quantity"))
                  .setScale(2, RoundingMode.HALF_UP);
              try (PreparedStatement itemPs = conn.prepareStatement(
                  "INSERT INTO billing_plan_item (id, tenant_id, billing_plan_id, source_rule_id, charge_type, "
                      + "period_start, period_end, due_date, planned_amount, calculation_trace) "
                      + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                itemPs.setLong(1, idGenerator.getAsLong());
                itemPs.setLong(2, tenantId);
                itemPs.setLong(3, planId);
                itemPs.setLong(4, ruleId);
                itemPs.setString(5, chargeType);
                itemPs.setTimestamp(6, Timestamp.valueOf(startDate.atStartOfDay()));
                itemPs.setTimestamp(7, Timestamp.valueOf(endDate.atStartOfDay()));
                itemPs.setDate(8, Date.valueOf(startDate));
                itemPs.setBigDecimal(9, planned);
                itemPs.setString(10, "{\"ruleId\":" + ruleId + ",\"snapshotVersion\":" + agreementSnapshotVersion + "}");
                itemPs.executeUpdate();
              }
              ruleCount++;
            }
          }
        }
        conn.commit();
        committed = true;
        return new MaterializePlanResult(planId, agreementId, agreementSnapshotVersion, ruleCount, "ACTIVE");
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public UtilityPreviewResult previewUtilityCharge(long tenantId, long usagePeriodId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT meter_id, utility_type, billable_usage, tariff_plan_id, status "
                 + "FROM utility_usage_period WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, usagePeriodId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(BILLING_NOT_FOUND);
        }
        long meterId = rs.getLong("meter_id");
        String utilityType = rs.getString("utility_type");
        BigDecimal usage = rs.getBigDecimal("billable_usage");
        long tariffPlanId = rs.getLong("tariff_plan_id");
        String status = rs.getString("status");

        BigDecimal unitPrice = BigDecimal.ONE;
        try (PreparedStatement tierPs = conn.prepareStatement(
            "SELECT unit_price FROM utility_tariff_tier WHERE tenant_id = ? AND tariff_plan_id = ? "
                + "ORDER BY tier_no ASC LIMIT 1")) {
          tierPs.setLong(1, tenantId);
          tierPs.setLong(2, tariffPlanId);
          try (ResultSet trs = tierPs.executeQuery()) {
            if (trs.next()) {
              unitPrice = trs.getBigDecimal("unit_price");
            }
          }
        }
        BigDecimal estimated = usage.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
        return new UtilityPreviewResult(usagePeriodId, meterId, utilityType, usage, tariffPlanId, estimated, status);
      }
    }
  }

  public PropertyFeePreviewResult previewPropertyManagementFee(
      long tenantId, long agreementId, long ruleId, LocalDate periodStart, LocalDate periodEnd) throws SQLException {
    if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new IllegalArgumentException("Invalid periodStart/periodEnd");
    }
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT unit_price, quantity FROM billing_rule "
                 + "WHERE tenant_id = ? AND agreement_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      ps.setLong(3, ruleId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(BILLING_NOT_FOUND);
        }
        BigDecimal unitPrice = rs.getBigDecimal("unit_price");
        BigDecimal quantity = rs.getBigDecimal("quantity");
        long days = ChronoUnit.DAYS.between(periodStart, periodEnd) + 1;
        BigDecimal monthly = unitPrice.multiply(quantity);
        BigDecimal preview = monthly.multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(30), 2, RoundingMode.HALF_UP);
        return new PropertyFeePreviewResult(agreementId, ruleId, periodStart, periodEnd, days, unitPrice, quantity, preview);
      }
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
    String unitCode = utilityType.contains("WATER") ? "M3" : "KWH";
    long planId = idGenerator.getAsLong();

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int nextVer = 1;
        try (PreparedStatement maxPs = conn.prepareStatement(
            "SELECT COALESCE(MAX(version_no), 0) + 1 FROM utility_tariff_plan WHERE tenant_id = ? AND tariff_code = ?")) {
          maxPs.setLong(1, tenantId);
          maxPs.setString(2, code);
          try (ResultSet rs = maxPs.executeQuery()) {
            if (rs.next()) nextVer = rs.getInt(1);
          }
        }
        try (PreparedStatement ins = conn.prepareStatement(
            "INSERT INTO utility_tariff_plan (id, tenant_id, tariff_code, tariff_name, utility_type, "
                + "pricing_mode, currency, unit_code, version_no, effective_from, effective_to, status, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
          ins.setLong(1, planId);
          ins.setLong(2, tenantId);
          ins.setString(3, code);
          ins.setString(4, code);
          ins.setString(5, utilityType);
          ins.setString(6, pricingMode);
          ins.setString(7, currency.trim().toUpperCase());
          ins.setString(8, unitCode);
          ins.setInt(9, nextVer);
          ins.setTimestamp(10, Timestamp.from(effFrom));
          ins.setTimestamp(11, effectiveTo == null ? null : Timestamp.from(effectiveTo));
          ins.setTimestamp(12, Timestamp.from(now));
          ins.setTimestamp(13, Timestamp.from(now));
          ins.executeUpdate();
        }
        if ("TIERED".equals(pricingMode) && tiers != null) {
          BigDecimal prevBound = BigDecimal.ZERO;
          int idx = 1;
          for (TariffTierCmd tier : tiers) {
            insertTier(conn, tenantId, planId, idx++, prevBound, tier.upperBound(), null, tier.unitPrice());
            prevBound = tier.upperBound() != null ? tier.upperBound() : prevBound;
          }
        } else if ("TIME_OF_USE".equals(pricingMode) && timeOfUseRates != null) {
          int idx = 1;
          for (TouRateCmd rate : timeOfUseRates) {
            insertTier(conn, tenantId, planId, idx++, BigDecimal.ZERO, null, rate.periodCode(), rate.unitPrice());
          }
        } else if (flatUnitPrice != null) {
          insertTier(conn, tenantId, planId, 1, BigDecimal.ZERO, null, "FLAT", flatUnitPrice);
        }
        conn.commit();
        committed = true;
        return new UtilityTariffPlanView(
            planId, tenantId, code, utilityType, pricingMode,
            currency.trim().toUpperCase(), unitCode, nextVer, "ACTIVE");
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  private void insertTier(
      Connection conn, long tenantId, long planId, int tierNo, BigDecimal from,
      BigDecimal to, String bucket, BigDecimal unitPrice) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO utility_tariff_tier (id, tenant_id, tariff_plan_id, tier_no, threshold_from, "
            + "threshold_to, time_bucket, unit_price) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setLong(3, planId);
      ps.setInt(4, tierNo);
      ps.setBigDecimal(5, from);
      if (to == null) ps.setNull(6, Types.DECIMAL); else ps.setBigDecimal(6, to);
      ps.setString(7, bucket);
      ps.setBigDecimal(8, unitPrice);
      ps.executeUpdate();
    }
  }
}
