package com.company.alop.agreement.application.sale;

import com.company.alop.agreement.domain.sale.SalePresaleDomain;
import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free optimistic-CAS application service for Approach 1 first-hand presale workflows
 * inside {@code alop-agreement}. Never uses {@code SELECT ... FOR UPDATE}.
 */
public class SalePresaleService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;

  public SalePresaleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null, null);
  }

  public SalePresaleService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(dataSource, idGenerator, clock, auditLogWriter, null, null);
  }

  public SalePresaleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcAuditLogWriter auditLogWriter,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public record SubscriptionItemCmd(long resourceUnitId, BigDecimal estimatedArea, BigDecimal listUnitPrice, BigDecimal agreedAmount) {}

  public record SubscriptionView(long id, String subscriptionNo, String status, int version) {}

  public record ContractView(long id, String contractNo, String status, int version) {}

  public record FilingView(long id, String filingRequestNo, String govFilingNo, String status, int version) {}

  public record AreaSettlementView(
      long id, String settlementNo, BigDecimal diffArea, BigDecimal buyerPayableDiff,
      BigDecimal developerAbsorbedAmount, boolean buyerCanCancel, String status) {}

  public record CommissionView(
      long id, String commissionNo, long contractId, long beneficiarySupplierId,
      BigDecimal grossCommission, BigDecimal clawbackAmount, String triggerStage, String status) {}

  public record AppSaleProgressView(
      String contractNo,
      String status,
      String filingStatus,
      String areaSettlementStatus,
      String escrowStatus,
      String plannedDeliveryDate) {}

  public long createPermit(
      long tenantId, long assetId, String permitNo, String authority,
      BigDecimal approvedArea, int approvedUnits, Instant validFrom, Instant validTo) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO sale_project_permit (id, tenant_id, asset_id, permit_no, issuing_authority, "
                 + "approved_area, approved_units, valid_from, valid_to, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setLong(3, assetId);
      ps.setString(4, permitNo.trim());
      ps.setString(5, authority.trim());
      ps.setBigDecimal(6, approvedArea);
      ps.setInt(7, approvedUnits);
      ps.setTimestamp(8, Timestamp.from(validFrom));
      ps.setTimestamp(9, validTo == null ? null : Timestamp.from(validTo));
      ps.setTimestamp(10, Timestamp.from(now));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public long createEscrowAccount(
      long tenantId, long assetId, long permitId, String bankCode, String bankName,
      String accountCiphertext, String accountMasked, String accountType,
      BigDecimal capAmount, long operatorId) throws SQLException {
    if (accountCiphertext == null || accountCiphertext.isBlank()) {
      throw new IllegalArgumentException("accountCiphertext is required (plaintext forbidden)");
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    inTx(conn -> {
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_escrow_account (id, tenant_id, asset_id, permit_id, bank_code, bank_name, "
              + "account_no_ciphertext, account_masked, account_type, supervision_cap_amount, status, version, "
              + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
        ps.setLong(1, id);
        ps.setLong(2, tenantId);
        ps.setLong(3, assetId);
        ps.setLong(4, permitId);
        ps.setString(5, bankCode.trim());
        ps.setString(6, bankName.trim());
        ps.setString(7, accountCiphertext.trim());
        ps.setString(8, accountMasked.trim());
        ps.setString(9, accountType == null ? "ESCROW_KEY" : accountType.trim().toUpperCase());
        ps.setBigDecimal(10, capAmount == null ? BigDecimal.ZERO : capAmount);
        ps.setTimestamp(11, Timestamp.from(now));
        ps.setTimestamp(12, Timestamp.from(now));
        ps.executeUpdate();
      }
      appendAudit(conn, tenantId, operatorId, "SALE_ESCROW", id, "ESCROW_ACCOUNT_CREATED",
          null, "{\"status\":\"ACTIVE\",\"masked\":\"" + safeJson(accountMasked) + "\"}", null, now);
      return null;
    });
    return id;
  }

  /** Creates a multi-unit subscription and reserves every unit in {@code sale_inventory_guard} via CAS. */
  public SubscriptionView createAndReserveSubscription(
      long tenantId, long permitId, long assetId, long customerId, String deliveryMode,
      BigDecimal agreedTotalPrice, BigDecimal depositAmount, String depositRule,
      Instant expireAt, Long orgId, Long teamId, long ownerUserId,
      List<SubscriptionItemCmd> items) throws SQLException {
    if (items == null || items.isEmpty()) {
      throw new IllegalArgumentException("At least one resource unit item is required");
    }
    String mode = (deliveryMode == null || deliveryMode.isBlank()) ? "VACANT_DELIVERY" : deliveryMode.trim().toUpperCase();
    String rule = (depositRule == null || depositRule.isBlank()) ? "CONVERTIBLE" : depositRule.trim().toUpperCase();
    long subId = idGenerator.getAsLong();
    String subNo = "SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    Instant now = clock.instant();

    inTx(conn -> {
      ensurePermitActive(conn, tenantId, permitId);
      if ("VACANT_DELIVERY".equals(mode)) {
        for (SubscriptionItemCmd item : items) {
          if (hasFutureActiveLease(conn, tenantId, item.resourceUnitId(), expireAt)) {
            throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
          }
        }
      }
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_subscription (id, tenant_id, subscription_no, permit_id, asset_id, customer_id, "
              + "delivery_mode, agreed_total_price, deposit_amount, deposit_paid_amount, deposit_rule, "
              + "expire_at, org_id, team_id, owner_user_id, status, version, created_at, updated_at) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, 'DEPOSIT_PENDING', 0, ?, ?)")) {
        ps.setLong(1, subId);
        ps.setLong(2, tenantId);
        ps.setString(3, subNo);
        ps.setLong(4, permitId);
        ps.setLong(5, assetId);
        ps.setLong(6, customerId);
        ps.setString(7, mode);
        ps.setBigDecimal(8, agreedTotalPrice);
        ps.setBigDecimal(9, depositAmount);
        ps.setString(10, rule);
        ps.setTimestamp(11, Timestamp.from(expireAt));
        ps.setObject(12, orgId);
        ps.setObject(13, teamId);
        ps.setLong(14, ownerUserId);
        ps.setTimestamp(15, Timestamp.from(now));
        ps.setTimestamp(16, Timestamp.from(now));
        ps.executeUpdate();
      }
      for (SubscriptionItemCmd item : items) {
        lockInventoryGuard(conn, tenantId, item.resourceUnitId(), subId, now);
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO sale_subscription_item (id, tenant_id, subscription_id, resource_unit_id, "
                + "estimated_area, list_unit_price, agreed_amount) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, subId);
          ps.setLong(4, item.resourceUnitId());
          ps.setBigDecimal(5, item.estimatedArea());
          ps.setBigDecimal(6, item.listUnitPrice());
          ps.setBigDecimal(7, item.agreedAmount());
          ps.executeUpdate();
        }
      }
      appendAudit(conn, tenantId, ownerUserId, "SALE_SUBSCRIPTION", subId, "SUBSCRIPTION_RESERVED",
          null, "{\"status\":\"DEPOSIT_PENDING\",\"subscriptionNo\":\"" + subNo + "\"}", null, now);
      return null;
    });
    return new SubscriptionView(subId, subNo, "DEPOSIT_PENDING", 0);
  }

  public void confirmSubscriptionDepositPaid(long tenantId, long subscriptionId, BigDecimal paidAmount, int expectedVersion)
      throws SQLException {
    Instant now = clock.instant();
    inTx(conn -> {
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE sale_subscription SET deposit_paid_amount = deposit_paid_amount + ?, "
              + "status = CASE WHEN deposit_paid_amount + ? >= deposit_amount THEN 'ACTIVE' ELSE 'DEPOSIT_PENDING' END, "
              + "version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status = 'DEPOSIT_PENDING' AND version = ?")) {
        ps.setBigDecimal(1, paidAmount);
        ps.setBigDecimal(2, paidAmount);
        ps.setTimestamp(3, Timestamp.from(now));
        ps.setLong(4, tenantId);
        ps.setLong(5, subscriptionId);
        ps.setInt(6, expectedVersion);
        if (ps.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return null;
    });
  }

  /** Expires overdue {@code DEPOSIT_PENDING} subscriptions and releases inventory guards via CAS. */
  public int expireOverdueSubscriptions(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(batchSize, 500));
    Instant now = clock.instant();
    List<long[]> candidates = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, version FROM sale_subscription "
                 + "WHERE status = 'DEPOSIT_PENDING' AND expire_at < ? ORDER BY expire_at ASC, id ASC LIMIT ?")) {
      ps.setTimestamp(1, Timestamp.from(now));
      ps.setInt(2, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new long[]{rs.getLong(1), rs.getLong(2), rs.getInt(3)});
        }
      }
    }
    int expired = 0;
    for (long[] c : candidates) {
      long tenantId = c[0];
      long subId = c[1];
      int version = (int) c[2];
      boolean done = inTx(conn -> {
        int upd;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE sale_subscription SET status = 'EXPIRED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'DEPOSIT_PENDING' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, subId);
          ps.setInt(4, version);
          upd = ps.executeUpdate();
        }
        if (upd != 1) {
          return false;
        }
        releaseInventoryForSubscription(conn, tenantId, subId, now);
        return true;
      });
      if (done) {
        expired++;
      }
    }
    return expired;
  }

  /** Converts an {@code ACTIVE} subscription to a signed presale contract, immutable snapshot, and milestone plan. */
  public ContractView createAndSignContractFromSubscription(
      long tenantId, long subscriptionId, long escrowAccountId, String paymentMethod,
      BigDecimal downPaymentRatio, BigDecimal landCostDeduction, LocalDate plannedDeliveryDate,
      long operatorId) throws SQLException {
    long contractId = idGenerator.getAsLong();
    String contractNo = "SC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    Instant now = clock.instant();
    inTx(conn -> {
      long permitId;
      long assetId;
      long customerId;
      String deliveryMode;
      BigDecimal totalAmount;
      BigDecimal depositAmount;
      String depositRule;
      Long orgId;
      Long teamId;
      int subVer;
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT permit_id, asset_id, customer_id, delivery_mode, agreed_total_price, deposit_amount, "
              + "deposit_rule, org_id, team_id, status, version FROM sale_subscription WHERE tenant_id = ? AND id = ?")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, subscriptionId);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
          }
          if (!"ACTIVE".equals(rs.getString("status"))) {
            throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
          }
          permitId = rs.getLong("permit_id");
          assetId = rs.getLong("asset_id");
          customerId = rs.getLong("customer_id");
          deliveryMode = rs.getString("delivery_mode");
          totalAmount = rs.getBigDecimal("agreed_total_price");
          depositAmount = rs.getBigDecimal("deposit_amount");
          depositRule = rs.getString("deposit_rule");
          orgId = rs.getObject("org_id", Long.class);
          teamId = rs.getObject("team_id", Long.class);
          subVer = rs.getInt("version");
        }
      }

      BigDecimal estAreaSum = BigDecimal.ZERO;
      List<Object[]> subItems = new ArrayList<>();
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT resource_unit_id, estimated_area, agreed_amount FROM sale_subscription_item "
              + "WHERE tenant_id = ? AND subscription_id = ?")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, subscriptionId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            BigDecimal area = rs.getBigDecimal("estimated_area");
            estAreaSum = estAreaSum.add(area);
            subItems.add(new Object[]{rs.getLong("resource_unit_id"), area, rs.getBigDecimal("agreed_amount")});
          }
        }
      }
      if (subItems.isEmpty() || estAreaSum.compareTo(BigDecimal.ZERO) <= 0) {
        throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
      }
      BigDecimal avgUnitPrice = totalAmount.divide(estAreaSum, 8, java.math.RoundingMode.HALF_UP);

      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_contract (id, tenant_id, contract_no, subscription_id, permit_id, asset_id, "
              + "customer_id, delivery_mode, payment_method, estimated_area, unit_price, contract_total_amount, "
              + "land_cost_deduction, escrow_account_id, currency, planned_delivery_date, org_id, team_id, "
              + "owner_user_id, status, version, created_at, updated_at) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'CNY', ?, ?, ?, ?, 'SIGNED', 0, ?, ?)")) {
        ps.setLong(1, contractId);
        ps.setLong(2, tenantId);
        ps.setString(3, contractNo);
        ps.setLong(4, subscriptionId);
        ps.setLong(5, permitId);
        ps.setLong(6, assetId);
        ps.setLong(7, customerId);
        ps.setString(8, deliveryMode);
        ps.setString(9, paymentMethod.trim().toUpperCase());
        ps.setBigDecimal(10, estAreaSum);
        ps.setBigDecimal(11, avgUnitPrice);
        ps.setBigDecimal(12, totalAmount);
        ps.setBigDecimal(13, landCostDeduction == null ? BigDecimal.ZERO : landCostDeduction);
        ps.setLong(14, escrowAccountId);
        ps.setDate(15, Date.valueOf(plannedDeliveryDate));
        ps.setObject(16, orgId);
        ps.setObject(17, teamId);
        ps.setLong(18, operatorId);
        ps.setTimestamp(19, Timestamp.from(now));
        ps.setTimestamp(20, Timestamp.from(now));
        ps.executeUpdate();
      }

      for (Object[] si : subItems) {
        long unitId = (long) si[0];
        BigDecimal area = (BigDecimal) si[1];
        BigDecimal amt = (BigDecimal) si[2];
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO sale_contract_item (id, tenant_id, contract_id, resource_unit_id, estimated_area, "
                + "unit_price, amount) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, contractId);
          ps.setLong(4, unitId);
          ps.setBigDecimal(5, area);
          ps.setBigDecimal(6, avgUnitPrice);
          ps.setBigDecimal(7, amt);
          ps.executeUpdate();
        }
        try (PreparedStatement updGuard = conn.prepareStatement(
            "UPDATE sale_inventory_guard SET active_contract_id = ?, version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND resource_unit_id = ? AND active_subscription_id = ?")) {
          updGuard.setLong(1, contractId);
          updGuard.setTimestamp(2, Timestamp.from(now));
          updGuard.setLong(3, tenantId);
          updGuard.setLong(4, unitId);
          updGuard.setLong(5, subscriptionId);
          updGuard.executeUpdate();
        }
      }

      try (PreparedStatement updSub = conn.prepareStatement(
          "UPDATE sale_subscription SET status = 'CONVERTED', converted_contract_id = ?, version = version + 1, "
              + "updated_at = ? WHERE tenant_id = ? AND id = ? AND status = 'ACTIVE' AND version = ?")) {
        updSub.setLong(1, contractId);
        updSub.setTimestamp(2, Timestamp.from(now));
        updSub.setLong(3, tenantId);
        updSub.setLong(4, subscriptionId);
        updSub.setInt(5, subVer);
        if (updSub.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }

      List<SalePresaleDomain.MilestoneSpec> specs = SalePresaleDomain.buildMilestones(
          paymentMethod, totalAmount, depositAmount, depositRule, downPaymentRatio,
          LocalDate.ofInstant(now, java.time.ZoneOffset.UTC), escrowAccountId);
      for (SalePresaleDomain.MilestoneSpec spec : specs) {
        long milestoneId = idGenerator.getAsLong();
        String msStatus = "SUBSCRIPTION_DEPOSIT".equals(spec.milestoneType()) ? "SETTLED" : "PLANNED";
        BigDecimal paid = "SUBSCRIPTION_DEPOSIT".equals(spec.milestoneType()) ? spec.plannedAmount() : BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO sale_payment_milestone (id, tenant_id, contract_id, milestone_seq, milestone_type, "
                + "due_date, planned_amount, paid_amount, escrow_required, escrow_account_id, status, version) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)")) {
          ps.setLong(1, milestoneId);
          ps.setLong(2, tenantId);
          ps.setLong(3, contractId);
          ps.setInt(4, spec.seq());
          ps.setString(5, spec.milestoneType());
          ps.setDate(6, Date.valueOf(spec.dueDate()));
          ps.setBigDecimal(7, spec.plannedAmount());
          ps.setBigDecimal(8, paid);
          ps.setInt(9, spec.escrowRequired() ? 1 : 0);
          ps.setLong(10, spec.escrowAccountId());
          ps.setString(11, msStatus);
          ps.executeUpdate();
        }
        if ("PLANNED".equals(msStatus) && spec.plannedAmount().compareTo(BigDecimal.ZERO) > 0) {
          enqueueSaleBillingRequested(
              conn, tenantId, contractId, customerId, milestoneId, spec.escrowAccountId(),
              spec.milestoneType(), spec.plannedAmount(), spec.dueDate(), 1L, now);
        }
      }

      insertSnapshot(conn, tenantId, contractId, 1, "SIGNING",
          "{\"contractNo\":\"" + contractNo + "\",\"totalAmount\":\"" + totalAmount.toPlainString()
              + "\",\"estimatedArea\":\"" + estAreaSum.toPlainString() + "\"}", now);
      appendAudit(conn, tenantId, operatorId, "SALE_CONTRACT", contractId, "SALE_CONTRACT_SIGNED",
          null, "{\"status\":\"SIGNED\",\"contractNo\":\"" + contractNo + "\"}", null, now);
      return null;
    });
    return new ContractView(contractId, contractNo, "SIGNED", 0);
  }

  public FilingView submitFiling(long tenantId, long contractId, String provider, boolean timeoutUnknown, long operatorId)
      throws SQLException {
    long id = idGenerator.getAsLong();
    String reqNo = "FIL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();
    String status = timeoutUnknown ? "UNKNOWN" : "SUBMITTING";
    Instant now = clock.instant();
    inTx(conn -> {
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_online_filing (id, tenant_id, contract_id, filing_request_no, provider, "
              + "submitted_at, status, version, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)")) {
        ps.setLong(1, id);
        ps.setLong(2, tenantId);
        ps.setLong(3, contractId);
        ps.setString(4, reqNo);
        ps.setString(5, provider == null ? "MANUAL" : provider.trim().toUpperCase());
        ps.setTimestamp(6, Timestamp.from(now));
        ps.setString(7, status);
        ps.setTimestamp(8, Timestamp.from(now));
        ps.executeUpdate();
      }
      appendAudit(conn, tenantId, operatorId, "SALE_FILING", id, "FILING_SUBMITTED",
          null, "{\"status\":\"" + status + "\",\"requestNo\":\"" + reqNo + "\"}", null, now);
      return null;
    });
    return new FilingView(id, reqNo, null, status, 0);
  }

  public FilingView confirmFilingResult(
      long tenantId, long filingId, int expectedVersion, String targetStatus, String govFilingNo, long operatorId)
      throws SQLException {
    String norm = targetStatus.trim().toUpperCase();
    if (!"FILED".equals(norm) && !"REJECTED".equals(norm) && !"REVOKED".equals(norm)) {
      throw new IllegalArgumentException("targetStatus must be FILED, REJECTED, or REVOKED");
    }
    Instant now = clock.instant();
    return inTx(conn -> {
      long contractId;
      String reqNo;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT contract_id, filing_request_no FROM sale_online_filing WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, filingId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
          }
          contractId = rs.getLong("contract_id");
          reqNo = rs.getString("filing_request_no");
        }
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE sale_online_filing SET status = ?, gov_filing_no = COALESCE(?, gov_filing_no), "
              + "filed_at = CASE WHEN ? = 'FILED' THEN ? ELSE filed_at END, version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
        upd.setString(1, norm);
        upd.setString(2, govFilingNo);
        upd.setString(3, norm);
        upd.setTimestamp(4, Timestamp.from(now));
        upd.setTimestamp(5, Timestamp.from(now));
        upd.setLong(6, tenantId);
        upd.setLong(7, filingId);
        upd.setInt(8, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      if ("FILED".equals(norm)) {
        int snapVer = nextSnapshotVersion(conn, tenantId, contractId, "FILING");
        insertSnapshot(conn, tenantId, contractId, snapVer, "FILING",
            "{\"govFilingNo\":\"" + safeJson(govFilingNo) + "\"}", now);
      }
      appendAudit(conn, tenantId, operatorId, "SALE_FILING", filingId, "FILING_" + norm,
          null, "{\"status\":\"" + norm + "\",\"govFilingNo\":\"" + safeJson(govFilingNo) + "\"}", null, now);
      return new FilingView(filingId, reqNo, govFilingNo, norm, expectedVersion + 1);
    });
  }

  public AreaSettlementView settleAreaDifference(
      long tenantId, long contractId, BigDecimal measuredArea, String rule, BigDecimal excessRefundMultiplier,
      long operatorId) throws SQLException {
    Instant now = clock.instant();
    long settleId = idGenerator.getAsLong();
    String settleNo = "AREA-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    return inTx(conn -> {
      BigDecimal estimatedArea;
      BigDecimal unitPrice;
      long escrowId;
      long customerId;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT estimated_area, unit_price, escrow_account_id, customer_id FROM sale_contract WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, contractId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
          }
          estimatedArea = rs.getBigDecimal("estimated_area");
          unitPrice = rs.getBigDecimal("unit_price");
          escrowId = rs.getLong("escrow_account_id");
          customerId = rs.getLong("customer_id");
        }
      }
      SalePresaleDomain.AreaSettlementResult calc = SalePresaleDomain.calculateAreaSettlement(
          estimatedArea, measuredArea, unitPrice, rule, excessRefundMultiplier);
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_area_settlement (id, tenant_id, settlement_no, contract_id, estimated_area, "
              + "measured_area, diff_area, diff_ratio, unit_price, settlement_rule, buyer_payable_diff, "
              + "developer_absorbed_amount, buyer_can_cancel, status, version, created_at) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SETTLED', 0, ?)")) {
        ps.setLong(1, settleId);
        ps.setLong(2, tenantId);
        ps.setString(3, settleNo);
        ps.setLong(4, contractId);
        ps.setBigDecimal(5, calc.estimatedArea());
        ps.setBigDecimal(6, calc.measuredArea());
        ps.setBigDecimal(7, calc.diffArea());
        ps.setBigDecimal(8, calc.diffRatio());
        ps.setBigDecimal(9, unitPrice);
        ps.setString(10, rule == null ? "TIERED_3PCT" : rule.trim().toUpperCase());
        ps.setBigDecimal(11, calc.buyerPayableDiff());
        ps.setBigDecimal(12, calc.developerAbsorbedAmount());
        ps.setInt(13, calc.buyerCanCancel() ? 1 : 0);
        ps.setTimestamp(14, Timestamp.from(now));
        ps.executeUpdate();
      }
      if (calc.buyerPayableDiff().compareTo(BigDecimal.ZERO) != 0) {
        int nextSeq = nextMilestoneSeq(conn, tenantId, contractId);
        long milestoneId = idGenerator.getAsLong();
        LocalDate dueDate = LocalDate.ofInstant(now, java.time.ZoneOffset.UTC).plusDays(15);
        BigDecimal absAmt = calc.buyerPayableDiff().abs();
        String msType = calc.buyerPayableDiff().compareTo(BigDecimal.ZERO) > 0
            ? "AREA_DIFF_SUPPLEMENT" : "AREA_DIFF_REFUND";
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO sale_payment_milestone (id, tenant_id, contract_id, milestone_seq, milestone_type, "
                + "due_date, planned_amount, paid_amount, escrow_required, escrow_account_id, status, version) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, 1, ?, 'PLANNED', 0)")) {
          ps.setLong(1, milestoneId);
          ps.setLong(2, tenantId);
          ps.setLong(3, contractId);
          ps.setInt(4, nextSeq);
          ps.setString(5, msType);
          ps.setDate(6, Date.valueOf(dueDate));
          ps.setBigDecimal(7, absAmt);
          ps.setLong(8, escrowId);
          ps.executeUpdate();
        }
        if ("AREA_DIFF_SUPPLEMENT".equals(msType)) {
          enqueueSaleBillingRequested(
              conn, tenantId, contractId, customerId, milestoneId, escrowId, msType, absAmt, dueDate, 1L, now);
        }
      }
      insertSnapshot(conn, tenantId, contractId, 1, "AREA_SETTLEMENT",
          "{\"settlementNo\":\"" + settleNo + "\",\"buyerPayableDiff\":\"" + calc.buyerPayableDiff().toPlainString() + "\"}",
          now);
      appendAudit(conn, tenantId, operatorId, "SALE_AREA", settleId, "AREA_SETTLED",
          null, "{\"diffArea\":\"" + calc.diffArea().toPlainString()
              + "\",\"buyerPayableDiff\":\"" + calc.buyerPayableDiff().toPlainString() + "\"}", null, now);
      return new AreaSettlementView(settleId, settleNo, calc.diffArea(), calc.buyerPayableDiff(),
          calc.developerAbsorbedAmount(), calc.buyerCanCancel(), "SETTLED");
    });
  }

  public void markMilestoneSettled(long tenantId, long milestoneId, BigDecimal paidAmount, int expectedVersion)
      throws SQLException {
    inTx(conn -> {
      try (PreparedStatement ps = conn.prepareStatement(
          "UPDATE sale_payment_milestone SET paid_amount = paid_amount + ?, "
              + "status = CASE WHEN paid_amount + ? >= planned_amount THEN 'SETTLED' ELSE 'PARTIAL' END, "
              + "version = version + 1 WHERE tenant_id = ? AND id = ? AND version = ?")) {
        ps.setBigDecimal(1, paidAmount);
        ps.setBigDecimal(2, paidAmount);
        ps.setLong(3, tenantId);
        ps.setLong(4, milestoneId);
        ps.setInt(5, expectedVersion);
        if (ps.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return null;
    });
  }

  public long createAndUpdateMortgage(
      long tenantId, long contractId, String bankCode, String bankName, BigDecimal loanAmount,
      int termMonths, long escrowAccountId, String status) throws SQLException {
    long id = idGenerator.getAsLong();
    String no = "MTG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    Instant now = clock.instant();
    BigDecimal disbursed = "DISBURSED".equalsIgnoreCase(status) ? loanAmount : BigDecimal.ZERO;
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO sale_mortgage_application (id, tenant_id, mortgage_no, contract_id, bank_code, bank_name, "
                 + "loan_amount, loan_term_months, escrow_account_id, disbursed_amount, status, version, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, no);
      ps.setLong(4, contractId);
      ps.setString(5, bankCode.trim());
      ps.setString(6, bankName.trim());
      ps.setBigDecimal(7, loanAmount);
      ps.setInt(8, termMonths);
      ps.setLong(9, escrowAccountId);
      ps.setBigDecimal(10, disbursed);
      ps.setString(11, status.trim().toUpperCase());
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  /** Completes handover & title transfer only if all 5 presale closing gates pass. */
  public long completeTitleTransfer(
      long tenantId, long contractId, boolean deedTaxCleared, boolean maintenanceFundCleared,
      String certNo, long operatorId) throws SQLException {
    long transferId = idGenerator.getAsLong();
    String transferNo = "TRF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    Instant now = clock.instant();
    inTx(conn -> {
      String paymentMethod;
      String contractNo;
      long buyerCustomerId;
      int contractVer;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT payment_method, contract_no, customer_id, version FROM sale_contract WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, contractId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
          }
          paymentMethod = rs.getString("payment_method");
          contractNo = rs.getString("contract_no");
          buyerCustomerId = rs.getLong("customer_id");
          contractVer = rs.getInt("version");
        }
      }
      boolean allMilestonesSettled = count(conn,
          "SELECT COUNT(1) FROM sale_payment_milestone WHERE tenant_id = ? AND contract_id = ? "
              + "AND status NOT IN ('SETTLED', 'WAIVED', 'CANCELLED', 'REFUNDED')",
          tenantId, contractId) == 0;
      boolean mortgageRequired = "MORTGAGE".equals(paymentMethod);
      boolean mortgageDisbursed = !mortgageRequired || count(conn,
          "SELECT COUNT(1) FROM sale_mortgage_application WHERE tenant_id = ? AND contract_id = ? AND status = 'DISBURSED'",
          tenantId, contractId) > 0;
      boolean areaDiffSettled = count(conn,
          "SELECT COUNT(1) FROM sale_area_settlement WHERE tenant_id = ? AND contract_id = ? AND status = 'SETTLED'",
          tenantId, contractId) > 0;
      String filingStatus = singleString(conn,
          "SELECT status FROM sale_online_filing WHERE tenant_id = ? AND contract_id = ? ORDER BY id DESC LIMIT 1",
          tenantId, contractId);

      SalePresaleDomain.validateTitleTransferGates(
          allMilestonesSettled, mortgageRequired, mortgageDisbursed,
          areaDiffSettled, deedTaxCleared, maintenanceFundCleared, filingStatus);

      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_title_transfer (id, tenant_id, transfer_no, contract_id, handover_date, "
              + "deed_tax_cleared, maintenance_fund_cleared, area_diff_cleared, mortgage_registered, "
              + "cert_no, completed_at, status, version) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, 'COMPLETED', 0)")) {
        ps.setLong(1, transferId);
        ps.setLong(2, tenantId);
        ps.setString(3, transferNo);
        ps.setLong(4, contractId);
        ps.setDate(5, Date.valueOf(LocalDate.ofInstant(now, java.time.ZoneOffset.UTC)));
        ps.setInt(6, deedTaxCleared ? 1 : 0);
        ps.setInt(7, maintenanceFundCleared ? 1 : 0);
        ps.setInt(8, mortgageDisbursed ? 1 : 0);
        ps.setString(9, certNo);
        ps.setTimestamp(10, Timestamp.from(now));
        ps.executeUpdate();
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE sale_contract SET status = 'TITLE_TRANSFERRED', version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND version = ?")) {
        upd.setTimestamp(1, Timestamp.from(now));
        upd.setLong(2, tenantId);
        upd.setLong(3, contractId);
        upd.setInt(4, contractVer);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      try (PreparedStatement updGuard = conn.prepareStatement(
          "UPDATE sale_inventory_guard SET sale_status = 'SOLD', version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND active_contract_id = ?")) {
        updGuard.setTimestamp(1, Timestamp.from(now));
        updGuard.setLong(2, tenantId);
        updGuard.setLong(3, contractId);
        updGuard.executeUpdate();
      }
      List<Long> unitIds = new ArrayList<>();
      try (PreparedStatement selUnits = conn.prepareStatement(
          "SELECT resource_unit_id FROM sale_contract_item WHERE tenant_id = ? AND contract_id = ?")) {
        selUnits.setLong(1, tenantId);
        selUnits.setLong(2, contractId);
        try (ResultSet rs = selUnits.executeQuery()) {
          while (rs.next()) {
            unitIds.add(rs.getLong(1));
          }
        }
      }
      for (Long unitId : unitIds) {
        enqueueTitleTransferred(
            conn, tenantId, contractId, contractNo, unitId, buyerCustomerId, certNo, contractVer + 1L, now);
      }
      appendAudit(conn, tenantId, operatorId, "SALE_TRANSFER", transferId, "TITLE_TRANSFERRED",
          null, "{\"certNo\":\"" + safeJson(certNo) + "\"}", null, now);
      return null;
    });
    return transferId;
  }

  public long applyCancellation(
      long tenantId, String sourceType, long sourceId, String reasonCode, long applicantId,
      BigDecimal refundableAmount, BigDecimal forfeitedDeposit, BigDecimal penaltyAmount) throws SQLException {
    long id = idGenerator.getAsLong();
    String no = "CAN-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO sale_cancellation (id, tenant_id, cancel_no, source_type, source_id, reason_code, "
                 + "applicant_id, refundable_amount, forfeited_deposit_amount, penalty_amount, filing_revoked, "
                 + "status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'PENDING_APPROVAL', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, no);
      ps.setString(4, sourceType.trim().toUpperCase());
      ps.setLong(5, sourceId);
      ps.setString(6, reasonCode.trim().toUpperCase());
      ps.setLong(7, applicantId);
      ps.setBigDecimal(8, refundableAmount == null ? BigDecimal.ZERO : refundableAmount);
      ps.setBigDecimal(9, forfeitedDeposit == null ? BigDecimal.ZERO : forfeitedDeposit);
      ps.setBigDecimal(10, penaltyAmount == null ? BigDecimal.ZERO : penaltyAmount);
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  /** Approves cancellation enforcing SoD (applicant != approver) and marks paid commissions for clawback. */
  public void approveCancellation(long tenantId, long cancelId, int expectedVersion, long approverId)
      throws SQLException {
    Instant now = clock.instant();
    inTx(conn -> {
      long applicantId;
      String sourceType;
      long sourceId;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT applicant_id, source_type, source_id FROM sale_cancellation WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, cancelId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
          }
          applicantId = rs.getLong("applicant_id");
          sourceType = rs.getString("source_type");
          sourceId = rs.getLong("source_id");
        }
      }
      SalePresaleDomain.validateCancellationSod(applicantId, approverId);
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE sale_cancellation SET status = 'APPROVED', approver_id = ?, version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status = 'PENDING_APPROVAL' AND version = ?")) {
        upd.setLong(1, approverId);
        upd.setTimestamp(2, Timestamp.from(now));
        upd.setLong(3, tenantId);
        upd.setLong(4, cancelId);
        upd.setInt(5, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      if ("CONTRACT".equals(sourceType)) {
        try (PreparedStatement claw = conn.prepareStatement(
            "UPDATE sale_commission_record SET status = 'CLAWBACK_PENDING', clawback_amount = gross_commission, "
                + "version = version + 1 WHERE tenant_id = ? AND contract_id = ? AND status = 'PAID'")) {
          claw.setLong(1, tenantId);
          claw.setLong(2, sourceId);
          claw.executeUpdate();
        }
      }
      appendAudit(conn, tenantId, approverId, "SALE_CANCELLATION", cancelId, "CANCELLATION_APPROVED",
          "{\"status\":\"PENDING_APPROVAL\"}", "{\"status\":\"APPROVED\"}", null, now);
      return null;
    });
  }

  public CommissionView accrueCommission(
      long tenantId, long contractId, String channelType, long supplierId,
      BigDecimal baseAmount, BigDecimal rate, String triggerStage, String initialStatus) throws SQLException {
    long id = idGenerator.getAsLong();
    String no = "COM-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    BigDecimal gross = baseAmount.multiply(rate).setScale(2, java.math.RoundingMode.HALF_UP);
    String status = (initialStatus == null || initialStatus.isBlank()) ? "ACCRUED" : initialStatus.trim().toUpperCase();
    Instant now = clock.instant();
    inTx(conn -> {
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO sale_commission_record (id, tenant_id, commission_no, contract_id, channel_type, "
              + "beneficiary_supplier_id, commission_base_amount, commission_rate, gross_commission, "
              + "clawback_amount, trigger_stage, status, version) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 0)")) {
        ps.setLong(1, id);
        ps.setLong(2, tenantId);
        ps.setString(3, no);
        ps.setLong(4, contractId);
        ps.setString(5, channelType.trim().toUpperCase());
        ps.setLong(6, supplierId);
        ps.setBigDecimal(7, baseAmount);
        ps.setBigDecimal(8, rate);
        ps.setBigDecimal(9, gross);
        ps.setString(10, triggerStage.trim().toUpperCase());
        ps.setString(11, status);
        ps.executeUpdate();
      }
      if ("ELIGIBLE".equals(status)) {
        enqueueCommissionEligible(conn, tenantId, id, supplierId, gross, 1L, now);
      }
      return null;
    });
    return new CommissionView(id, no, contractId, supplierId, gross, BigDecimal.ZERO, triggerStage, status);
  }

  public void markCommissionEligible(long tenantId, long commissionId, int expectedVersion, long operatorId)
      throws SQLException {
    Instant now = clock.instant();
    inTx(conn -> {
      long supplierId;
      BigDecimal gross;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT beneficiary_supplier_id, gross_commission FROM sale_commission_record "
              + "WHERE tenant_id = ? AND id = ? AND status = 'ACCRUED'")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, commissionId);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
          }
          supplierId = rs.getLong(1);
          gross = rs.getBigDecimal(2);
        }
      }
      try (PreparedStatement upd = conn.prepareStatement(
          "UPDATE sale_commission_record SET status = 'ELIGIBLE', version = version + 1 "
              + "WHERE tenant_id = ? AND id = ? AND status = 'ACCRUED' AND version = ?")) {
        upd.setLong(1, tenantId);
        upd.setLong(2, commissionId);
        upd.setInt(3, expectedVersion);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      enqueueCommissionEligible(conn, tenantId, commissionId, supplierId, gross, expectedVersion + 1L, now);
      appendAudit(conn, tenantId, operatorId, "SALE_COMMISSION", commissionId, "COMMISSION_ELIGIBLE",
          "{\"status\":\"ACCRUED\"}", "{\"status\":\"ELIGIBLE\"}", null, now);
      return null;
    });
  }

  /** Strictly tenant-and-customer-scoped read view for {@code GET /api/app/v1/sales/progress}. */
  public List<AppSaleProgressView> listCustomerSaleProgress(long tenantId, long customerUserId) throws SQLException {
    List<AppSaleProgressView> items = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, contract_no, status, escrow_account_id, planned_delivery_date "
                 + "FROM sale_contract WHERE tenant_id = ? AND customer_id = ? ORDER BY id DESC LIMIT 50")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, customerUserId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          long cid = rs.getLong("id");
          long escrowId = rs.getLong("escrow_account_id");
          String filing = singleString(conn,
              "SELECT status FROM sale_online_filing WHERE tenant_id = ? AND contract_id = ? ORDER BY id DESC LIMIT 1",
              tenantId, cid);
          String area = singleString(conn,
              "SELECT status FROM sale_area_settlement WHERE tenant_id = ? AND contract_id = ? ORDER BY id DESC LIMIT 1",
              tenantId, cid);
          String escrow = singleString(conn,
              "SELECT status FROM sale_escrow_account WHERE tenant_id = ? AND id = ?",
              tenantId, escrowId);
          Date delivery = rs.getDate("planned_delivery_date");
          items.add(new AppSaleProgressView(
              rs.getString("contract_no"),
              rs.getString("status"),
              filing == null ? "NOT_SUBMITTED" : filing,
              area == null ? "PENDING" : area,
              escrow == null ? "UNKNOWN" : escrow,
              delivery == null ? "" : delivery.toLocalDate().toString()));
        }
      }
    }
    return List.copyOf(items);
  }

  /** Reconciles {@code UNKNOWN} online filings outside DB TX; never blind-retries or fabricates {@code FILED}. */
  public int reconcileUnknownFilings(SaleFilingProviderPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Object[]> rows = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, filing_request_no, version FROM sale_online_filing "
                 + "WHERE status = 'UNKNOWN' ORDER BY updated_at ASC, id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          rows.add(new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4)});
        }
      }
    }
    int resolved = 0;
    for (Object[] r : rows) {
      long tenantId = (long) r[0];
      long filingId = (long) r[1];
      String reqNo = (String) r[2];
      int version = (int) r[3];
      SaleFilingProviderPort.FilingQueryOutcome outcome = port.queryFilingStatus(tenantId, reqNo);
      if (outcome == null) {
        continue;
      }
      String norm = outcome.status() == null ? "UNKNOWN" : outcome.status().trim().toUpperCase();
      if ("FILED".equals(norm) || "REJECTED".equals(norm)) {
        try {
          confirmFilingResult(tenantId, filingId, version, norm, outcome.govFilingNo(), 0L);
          resolved++;
        } catch (BusinessException conflict) {
          // Concurrent update already resolved this row.
        }
      }
    }
    return resolved;
  }

  /** Reconciles {@code UNKNOWN} mortgage disbursements outside DB TX via CAS. */
  public int reconcileUnknownMortgages(SaleMortgageQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Object[]> rows = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, mortgage_no, provider_ref, version FROM sale_mortgage_application "
                 + "WHERE status = 'UNKNOWN' ORDER BY updated_at ASC, id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          rows.add(new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getInt(5)});
        }
      }
    }
    int resolved = 0;
    Instant now = clock.instant();
    for (Object[] r : rows) {
      long tenantId = (long) r[0];
      long mortgageId = (long) r[1];
      String mortgageNo = (String) r[2];
      String providerRef = (String) r[3];
      int version = (int) r[4];
      SaleMortgageQueryPort.MortgageQueryOutcome outcome = port.queryDisbursement(tenantId, mortgageNo, providerRef);
      if (outcome == null) {
        continue;
      }
      String norm = outcome.status() == null ? "UNKNOWN" : outcome.status().trim().toUpperCase();
      if ("DISBURSED".equals(norm) || "REJECTED".equals(norm)) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement upd = conn.prepareStatement(
                 "UPDATE sale_mortgage_application SET status = ?, disbursed_amount = ?, "
                     + "provider_ref = COALESCE(?, provider_ref), version = version + 1, updated_at = ? "
                     + "WHERE tenant_id = ? AND id = ? AND status = 'UNKNOWN' AND version = ?")) {
          upd.setString(1, norm);
          upd.setBigDecimal(2, "DISBURSED".equals(norm) && outcome.disbursedAmount() != null
              ? outcome.disbursedAmount() : BigDecimal.ZERO);
          upd.setString(3, outcome.bankRef());
          upd.setTimestamp(4, Timestamp.from(now));
          upd.setLong(5, tenantId);
          upd.setLong(6, mortgageId);
          upd.setInt(7, version);
          if (upd.executeUpdate() == 1) {
            resolved++;
          }
        }
      }
    }
    return resolved;
  }

  private void enqueueSaleBillingRequested(
      Connection conn, long tenantId, long contractId, long customerId, long milestoneId,
      long escrowAccountId, String milestoneType, BigDecimal plannedAmount, LocalDate dueDate,
      long aggregateVersion, Instant now) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"sales.billing.requested.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"SaleContract\",\"aggregateId\":\"" + contractId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"contractId\":" + contractId
        + ",\"customerId\":" + customerId
        + ",\"milestoneId\":" + milestoneId
        + ",\"escrowAccountId\":" + escrowAccountId
        + ",\"milestoneType\":\"" + safeJson(milestoneType)
        + "\",\"plannedAmount\":\"" + plannedAmount.toPlainString()
        + "\",\"dueDate\":\"" + dueDate + "\"}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "SaleContract",
        Long.toString(contractId), aggregateVersion, "sales.billing.requested.v1", "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
  }

  private void enqueueTitleTransferred(
      Connection conn, long tenantId, long contractId, String contractNo, long resourceUnitId,
      long buyerCustomerId, String certNo, long aggregateVersion, Instant now) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"sales.title.transferred.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"SaleContract\",\"aggregateId\":\"" + contractId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"contractId\":" + contractId
        + ",\"contractNo\":\"" + safeJson(contractNo)
        + "\",\"resourceUnitId\":" + resourceUnitId
        + ",\"buyerCustomerId\":" + buyerCustomerId
        + ",\"certNo\":\"" + safeJson(certNo) + "\"}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "SaleContract",
        Long.toString(contractId), aggregateVersion, "sales.title.transferred.v1", "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
  }

  private void enqueueCommissionEligible(
      Connection conn, long tenantId, long commissionId, long supplierId,
      BigDecimal grossCommission, long aggregateVersion, Instant now) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"sales.commission.eligible.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"SaleCommission\",\"aggregateId\":\"" + commissionId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"commissionId\":" + commissionId
        + ",\"beneficiarySupplierId\":" + supplierId
        + ",\"grossCommission\":\"" + grossCommission.toPlainString()
        + "\",\"currency\":\"CNY\"}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "SaleCommission",
        Long.toString(commissionId), aggregateVersion, "sales.commission.eligible.v1", "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
  }

  public boolean hasFutureLease(long tenantId, long resourceUnitId, Instant after) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      return hasFutureActiveLease(conn, tenantId, resourceUnitId, after);
    }
  }

  private static boolean hasFutureActiveLease(Connection conn, long tenantId, long resourceUnitId, Instant after)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT 1 FROM agreement a JOIN agreement_item i ON i.tenant_id = a.tenant_id AND i.agreement_id = a.id "
            + "WHERE a.tenant_id = ? AND i.resource_unit_id = ? AND a.agreement_type = 'LEASE' "
            + "AND a.status NOT IN ('CLOSED', 'TERMINATED', 'CANCELLED', 'VOID', 'EXPIRED') "
            + "AND i.end_time > ? LIMIT 1")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, resourceUnitId);
      ps.setTimestamp(3, Timestamp.from(after));
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private static void ensurePermitActive(Connection conn, long tenantId, long permitId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT status FROM sale_project_permit WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, permitId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next() || !"ACTIVE".equals(rs.getString("status"))) {
          throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
        }
      }
    }
  }

  private static void lockInventoryGuard(Connection conn, long tenantId, long unitId, long subId, Instant now)
      throws SQLException {
    Integer version = null;
    String status = null;
    try (PreparedStatement sel = conn.prepareStatement(
        "SELECT sale_status, version FROM sale_inventory_guard WHERE tenant_id = ? AND resource_unit_id = ?")) {
      sel.setLong(1, tenantId);
      sel.setLong(2, unitId);
      try (ResultSet rs = sel.executeQuery()) {
        if (rs.next()) {
          status = rs.getString("sale_status");
          version = rs.getInt("version");
        }
      }
    }
    if (version == null) {
      try (PreparedStatement ins = conn.prepareStatement(
          "INSERT INTO sale_inventory_guard (tenant_id, resource_unit_id, sale_status, active_subscription_id, "
              + "version, updated_at) VALUES (?, ?, 'SALE_RESERVED', ?, 0, ?)")) {
        ins.setLong(1, tenantId);
        ins.setLong(2, unitId);
        ins.setLong(3, subId);
        ins.setTimestamp(4, Timestamp.from(now));
        ins.executeUpdate();
      } catch (SQLException dup) {
        if (dup.getErrorCode() == 1062 || "23505".equals(dup.getSQLState())) {
          throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
        }
        throw dup;
      }
      return;
    }
    if (!"FOR_SALE".equals(status)) {
      throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
    }
    try (PreparedStatement upd = conn.prepareStatement(
        "UPDATE sale_inventory_guard SET sale_status = 'SALE_RESERVED', active_subscription_id = ?, "
            + "version = version + 1, updated_at = ? "
            + "WHERE tenant_id = ? AND resource_unit_id = ? AND sale_status = 'FOR_SALE' AND version = ?")) {
      upd.setLong(1, subId);
      upd.setTimestamp(2, Timestamp.from(now));
      upd.setLong(3, tenantId);
      upd.setLong(4, unitId);
      upd.setInt(5, version);
      if (upd.executeUpdate() != 1) {
        throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
      }
    }
  }

  private static void releaseInventoryForSubscription(Connection conn, long tenantId, long subId, Instant now)
      throws SQLException {
    try (PreparedStatement upd = conn.prepareStatement(
        "UPDATE sale_inventory_guard SET sale_status = 'FOR_SALE', active_subscription_id = NULL, "
            + "version = version + 1, updated_at = ? "
            + "WHERE tenant_id = ? AND active_subscription_id = ? AND sale_status = 'SALE_RESERVED'")) {
      upd.setTimestamp(1, Timestamp.from(now));
      upd.setLong(2, tenantId);
      upd.setLong(3, subId);
      upd.executeUpdate();
    }
  }

  private void insertSnapshot(
      Connection conn, long tenantId, long contractId, int version, String type, String payload, Instant now)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO sale_contract_snapshot (id, tenant_id, contract_id, snapshot_version, snapshot_type, "
            + "payload, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setLong(3, contractId);
      ps.setInt(4, version);
      ps.setString(5, type);
      ps.setString(6, payload);
      ps.setTimestamp(7, Timestamp.from(now));
      ps.executeUpdate();
    }
  }

  private void appendAudit(
      Connection conn, long tenantId, long operatorId, String bizType, long bizId,
      String action, String beforeJson, String afterJson, String reason, Instant now) throws SQLException {
    if (auditLogWriter != null) {
      auditLogWriter.append(conn, AuditLogEntry.simple(
          tenantId, operatorId, bizType, bizId, action, beforeJson, afterJson, reason, null, now));
    }
  }

  private static int nextSnapshotVersion(Connection conn, long tenantId, long contractId, String type)
      throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT COALESCE(MAX(snapshot_version), 0) + 1 FROM sale_contract_snapshot "
            + "WHERE tenant_id = ? AND contract_id = ? AND snapshot_type = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, contractId);
      ps.setString(3, type);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getInt(1) : 1;
      }
    }
  }

  private static int nextMilestoneSeq(Connection conn, long tenantId, long contractId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT COALESCE(MAX(milestone_seq), 0) + 1 FROM sale_payment_milestone WHERE tenant_id = ? AND contract_id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, contractId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getInt(1) : 1;
      }
    }
  }

  private static long count(Connection conn, String sql, long tenantId, long contractId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, contractId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong(1) : 0L;
      }
    }
  }

  private static String singleString(Connection conn, String sql, long tenantId, long contractId) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setLong(2, contractId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getString(1) : null;
      }
    }
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  @FunctionalInterface
  private interface TxAction<T> {
    T run(Connection conn) throws SQLException;
  }

  private <T> T inTx(TxAction<T> action) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        T result = action.run(conn);
        conn.commit();
        committed = true;
        return result;
      } catch (SQLException | RuntimeException | Error ex) {
        try {
          conn.rollback();
          rolledBack = true;
        } catch (SQLException rbEx) {
          ex.addSuppressed(rbEx);
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try {
            conn.setAutoCommit(prev);
          } catch (SQLException ignored) {
          }
        }
      }
    }
  }
}
