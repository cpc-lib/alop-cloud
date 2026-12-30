package cc.ivera.alop.agreement.application.sale;

import cc.ivera.alop.agreement.domain.sale.SalePresaleDomain;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleCancellationEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleCommissionRecordEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleContractEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleInventoryGuardEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleMortgageApplicationEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleOnlineFilingEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SalePaymentMilestoneEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleSubscriptionEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.SaleSubscriptionItemEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.mapper.SalePresaleMapper;
import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free optimistic-CAS application service for Approach 1 first-hand presale workflows
 * inside {@code alop-agreement}. Never uses {@code SELECT ... FOR UPDATE}.
 */
public class SalePresaleService {

  private final SqlSessionFactory sqlSessionFactory;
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
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(SalePresaleMapper.class),
            List.of("mapper/SalePresaleMapper.xml")),
        idGenerator,
        clock,
        auditLogWriter,
        outboxStore,
        internalContextProvider);
  }

  public SalePresaleService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcAuditLogWriter auditLogWriter,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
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

  public record MilestoneView(
      long id, long contractId, int milestoneSeq, String milestoneType, LocalDate dueDate,
      BigDecimal plannedAmount, BigDecimal paidAmount, boolean escrowRequired,
      Long escrowAccountId, String status, int version) {}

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
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(SalePresaleMapper.class).insertPermit(
          id, tenantId, assetId, permitNo.trim(), authority.trim(),
          approvedArea, approvedUnits, toUtc(validFrom), validTo == null ? null : toUtc(validTo), now);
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
    LocalDateTime nowDt = toUtc(now);
    inTx((session, mapper) -> {
      mapper.insertEscrowAccount(
          id, tenantId, assetId, permitId, bankCode.trim(), bankName.trim(),
          accountCiphertext.trim(), accountMasked.trim(),
          accountType == null ? "ESCROW_KEY" : accountType.trim().toUpperCase(),
          capAmount == null ? BigDecimal.ZERO : capAmount, nowDt);
      appendAudit(session, tenantId, operatorId, "SALE_ESCROW", id, "ESCROW_ACCOUNT_CREATED",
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
    LocalDateTime nowDt = toUtc(now);
    LocalDateTime expireDt = toUtc(expireAt);

    // Sort and deduplicate by resourceUnitId asc so multi-unit subscriptions lock inventory guards
    // in canonical order and never deadlock under concurrent overlapping orders (P1-17).
    java.util.Map<Long, SubscriptionItemCmd> canonicalItems = new java.util.TreeMap<>();
    for (SubscriptionItemCmd item : items) {
      if (item == null) {
        continue;
      }
      canonicalItems.putIfAbsent(item.resourceUnitId(), item);
    }
    if (canonicalItems.isEmpty()) {
      throw new IllegalArgumentException("At least one resource unit item is required");
    }
    List<SubscriptionItemCmd> orderedItems = new ArrayList<>(canonicalItems.values());

    inTx((session, mapper) -> {
      ensurePermitActive(mapper, tenantId, permitId);
      if ("VACANT_DELIVERY".equals(mode)) {
        for (SubscriptionItemCmd item : orderedItems) {
          if (mapper.hasFutureActiveLease(tenantId, item.resourceUnitId(), expireDt) != null) {
            throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
          }
        }
      }
      mapper.insertSubscription(
          subId, tenantId, subNo, permitId, assetId, customerId, mode,
          agreedTotalPrice, depositAmount, rule, expireDt, orgId, teamId, ownerUserId, nowDt);
      for (SubscriptionItemCmd item : orderedItems) {
        lockInventoryGuard(mapper, tenantId, item.resourceUnitId(), subId, nowDt);
        mapper.insertSubscriptionItem(
            idGenerator.getAsLong(), tenantId, subId, item.resourceUnitId(),
            item.estimatedArea(), item.listUnitPrice(), item.agreedAmount());
      }
      appendAudit(session, tenantId, ownerUserId, "SALE_SUBSCRIPTION", subId, "SUBSCRIPTION_RESERVED",
          null, "{\"status\":\"DEPOSIT_PENDING\",\"subscriptionNo\":\"" + subNo + "\"}", null, now);
      return null;
    });
    return new SubscriptionView(subId, subNo, "DEPOSIT_PENDING", 0);
  }

  public void confirmSubscriptionDepositPaid(long tenantId, long subscriptionId, BigDecimal paidAmount, int expectedVersion)
      throws SQLException {
    LocalDateTime nowDt = toUtc(clock.instant());
    inTx((session, mapper) -> {
      if (mapper.confirmSubscriptionDepositPaid(tenantId, subscriptionId, paidAmount, expectedVersion, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return null;
    });
  }

  /** Expires overdue {@code DEPOSIT_PENDING} subscriptions and releases inventory guards via CAS. */
  public int expireOverdueSubscriptions(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(batchSize, 500));
    LocalDateTime nowDt = toUtc(clock.instant());
    List<long[]> candidates = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (SaleSubscriptionEntity r : session.getMapper(SalePresaleMapper.class).listExpiredPendingSubscriptions(nowDt, limit)) {
        candidates.add(new long[]{r.getTenantId(), r.getId(), r.getVersion()});
      }
    }
    int expired = 0;
    for (long[] c : candidates) {
      long tenantId = c[0];
      long subId = c[1];
      int version = (int) c[2];
      boolean done = inTx((session, mapper) -> {
        if (mapper.expireSubscription(tenantId, subId, version, nowDt) != 1) {
          return false;
        }
        mapper.releaseInventoryForSubscription(tenantId, subId, nowDt);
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
    LocalDateTime nowDt = toUtc(now);
    inTx((session, mapper) -> {
      SaleSubscriptionEntity sub = mapper.findSubscriptionForContract(tenantId, subscriptionId);
      if (sub == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      if (!"ACTIVE".equals(sub.getStatus())) {
        throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
      }
      long permitId = sub.getPermitId();
      long assetId = sub.getAssetId();
      long customerId = sub.getCustomerId();
      String deliveryMode = sub.getDeliveryMode();
      BigDecimal totalAmount = sub.getAgreedTotalPrice();
      BigDecimal depositAmount = sub.getDepositAmount();
      String depositRule = sub.getDepositRule();
      Long orgId = sub.getOrgId();
      Long teamId = sub.getTeamId();
      int subVer = sub.getVersion();

      BigDecimal estAreaSum = BigDecimal.ZERO;
      List<Object[]> subItems = new ArrayList<>();
      for (SaleSubscriptionItemEntity r : mapper.listSubscriptionItems(tenantId, subscriptionId)) {
        BigDecimal area = r.getEstimatedArea();
        estAreaSum = estAreaSum.add(area);
        subItems.add(new Object[]{r.getResourceUnitId(), area, r.getAgreedAmount()});
      }
      if (subItems.isEmpty() || estAreaSum.compareTo(BigDecimal.ZERO) <= 0) {
        throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
      }
      BigDecimal avgUnitPrice = totalAmount.divide(estAreaSum, 8, RoundingMode.HALF_UP);

      mapper.insertContract(
          contractId, tenantId, contractNo, subscriptionId, permitId, assetId,
          customerId, deliveryMode, paymentMethod.trim().toUpperCase(),
          estAreaSum, avgUnitPrice, totalAmount,
          landCostDeduction == null ? BigDecimal.ZERO : landCostDeduction,
          escrowAccountId, plannedDeliveryDate, orgId, teamId, operatorId, nowDt);

      for (Object[] si : subItems) {
        long unitId = (long) si[0];
        BigDecimal area = (BigDecimal) si[1];
        BigDecimal amt = (BigDecimal) si[2];
        mapper.insertContractItem(idGenerator.getAsLong(), tenantId, contractId, unitId, area, avgUnitPrice, amt);
        mapper.assignContractToInventoryGuard(tenantId, unitId, subscriptionId, contractId, nowDt);
      }

      if (mapper.markSubscriptionConverted(tenantId, subscriptionId, contractId, subVer, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }

      List<SalePresaleDomain.MilestoneSpec> specs = SalePresaleDomain.buildMilestones(
          paymentMethod, totalAmount, depositAmount, depositRule, downPaymentRatio,
          LocalDate.ofInstant(now, ZoneOffset.UTC), escrowAccountId);
      for (SalePresaleDomain.MilestoneSpec spec : specs) {
        long milestoneId = idGenerator.getAsLong();
        String msStatus = "SUBSCRIPTION_DEPOSIT".equals(spec.milestoneType()) ? "SETTLED" : "PLANNED";
        BigDecimal paid = "SUBSCRIPTION_DEPOSIT".equals(spec.milestoneType()) ? spec.plannedAmount() : BigDecimal.ZERO;
        mapper.insertPaymentMilestone(
            milestoneId, tenantId, contractId, spec.seq(), spec.milestoneType(),
            spec.dueDate(), spec.plannedAmount(), paid, spec.escrowRequired() ? 1 : 0,
            spec.escrowAccountId(), msStatus);
        if ("PLANNED".equals(msStatus) && spec.plannedAmount().compareTo(BigDecimal.ZERO) > 0) {
          enqueueSaleBillingRequested(
              session, tenantId, contractId, customerId, milestoneId, spec.escrowAccountId(),
              spec.milestoneType(), spec.plannedAmount(), spec.dueDate(), 1L, now);
        }
      }

      mapper.insertContractSnapshot(
          idGenerator.getAsLong(), tenantId, contractId, 1, "SIGNING",
          "{\"contractNo\":\"" + contractNo + "\",\"totalAmount\":\"" + totalAmount.toPlainString()
              + "\",\"estimatedArea\":\"" + estAreaSum.toPlainString() + "\"}", nowDt);
      appendAudit(session, tenantId, operatorId, "SALE_CONTRACT", contractId, "SALE_CONTRACT_SIGNED",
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
    LocalDateTime nowDt = toUtc(now);
    inTx((session, mapper) -> {
      mapper.insertOnlineFiling(
          id, tenantId, contractId, reqNo, provider == null ? "MANUAL" : provider.trim().toUpperCase(), status, nowDt);
      appendAudit(session, tenantId, operatorId, "SALE_FILING", id, "FILING_SUBMITTED",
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
    LocalDateTime nowDt = toUtc(now);
    return inTx((session, mapper) -> {
      SaleOnlineFilingEntity f = mapper.findOnlineFiling(tenantId, filingId);
      if (f == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      long contractId = f.getContractId();
      String reqNo = f.getFilingRequestNo();
      if (mapper.updateOnlineFilingResult(tenantId, filingId, expectedVersion, norm, govFilingNo, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if ("FILED".equals(norm)) {
        int snapVer = mapper.nextSnapshotVersion(tenantId, contractId, "FILING");
        mapper.insertContractSnapshot(
            idGenerator.getAsLong(), tenantId, contractId, snapVer, "FILING",
            "{\"govFilingNo\":\"" + safeJson(govFilingNo) + "\"}", nowDt);
      }
      appendAudit(session, tenantId, operatorId, "SALE_FILING", filingId, "FILING_" + norm,
          null, "{\"status\":\"" + norm + "\",\"govFilingNo\":\"" + safeJson(govFilingNo) + "\"}", null, now);
      return new FilingView(filingId, reqNo, govFilingNo, norm, expectedVersion + 1);
    });
  }

  public AreaSettlementView settleAreaDifference(
      long tenantId, long contractId, BigDecimal measuredArea, String rule, BigDecimal excessRefundMultiplier,
      long operatorId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    long settleId = idGenerator.getAsLong();
    String settleNo = "AREA-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    return inTx((session, mapper) -> {
      SaleContractEntity c = mapper.findContractForAreaSettlement(tenantId, contractId);
      if (c == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      int contractVer = c.getVersion() == null ? 0 : c.getVersion();
      if (mapper.bumpContractVersionCas(tenantId, contractId, contractVer, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      BigDecimal estimatedArea = c.getEstimatedArea();
      BigDecimal unitPrice = c.getUnitPrice();
      long escrowId = c.getEscrowAccountId();
      long customerId = c.getCustomerId();
      SalePresaleDomain.AreaSettlementResult calc = SalePresaleDomain.calculateAreaSettlement(
          estimatedArea, measuredArea, unitPrice, rule, excessRefundMultiplier);
      mapper.insertAreaSettlement(
          settleId, tenantId, settleNo, contractId,
          calc.estimatedArea(), calc.measuredArea(), calc.diffArea(), calc.diffRatio(),
          unitPrice, rule == null ? "TIERED_3PCT" : rule.trim().toUpperCase(),
          calc.buyerPayableDiff(), calc.developerAbsorbedAmount(), calc.buyerCanCancel() ? 1 : 0, nowDt);
      if (calc.buyerPayableDiff().compareTo(BigDecimal.ZERO) != 0) {
        int nextSeq = mapper.nextMilestoneSeq(tenantId, contractId);
        long milestoneId = idGenerator.getAsLong();
        LocalDate dueDate = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(15);
        BigDecimal absAmt = calc.buyerPayableDiff().abs();
        String msType = calc.buyerPayableDiff().compareTo(BigDecimal.ZERO) > 0
            ? "AREA_DIFF_SUPPLEMENT" : "AREA_DIFF_REFUND";
        mapper.insertPaymentMilestone(
            milestoneId, tenantId, contractId, nextSeq, msType,
            dueDate, absAmt, BigDecimal.ZERO, 1, escrowId, "PLANNED");
        if ("AREA_DIFF_SUPPLEMENT".equals(msType)) {
          enqueueSaleBillingRequested(
              session, tenantId, contractId, customerId, milestoneId, escrowId, msType, absAmt, dueDate, 1L, now);
        }
      }
      mapper.insertContractSnapshot(
          idGenerator.getAsLong(), tenantId, contractId, 1, "AREA_SETTLEMENT",
          "{\"settlementNo\":\"" + settleNo + "\",\"buyerPayableDiff\":\"" + calc.buyerPayableDiff().toPlainString() + "\"}",
          nowDt);
      appendAudit(session, tenantId, operatorId, "SALE_AREA", settleId, "AREA_SETTLED",
          null, "{\"diffArea\":\"" + calc.diffArea().toPlainString()
              + "\",\"buyerPayableDiff\":\"" + calc.buyerPayableDiff().toPlainString() + "\"}", null, now);
      return new AreaSettlementView(settleId, settleNo, calc.diffArea(), calc.buyerPayableDiff(),
          calc.developerAbsorbedAmount(), calc.buyerCanCancel(), "SETTLED");
    });
  }

  public List<MilestoneView> listMilestones(long tenantId, long contractId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<SalePaymentMilestoneEntity> rows =
          session.getMapper(SalePresaleMapper.class).listPaymentMilestones(tenantId, contractId);
      List<MilestoneView> views = new ArrayList<>(rows.size());
      for (SalePaymentMilestoneEntity r : rows) {
        views.add(new MilestoneView(
            r.getId(),
            r.getContractId(),
            r.getMilestoneSeq() == null ? 0 : r.getMilestoneSeq(),
            r.getMilestoneType(),
            r.getDueDate(),
            r.getPlannedAmount() == null ? BigDecimal.ZERO : r.getPlannedAmount(),
            r.getPaidAmount() == null ? BigDecimal.ZERO : r.getPaidAmount(),
            r.getEscrowRequired() != null && r.getEscrowRequired() == 1,
            r.getEscrowAccountId(),
            r.getStatus(),
            r.getVersion() == null ? 0 : r.getVersion()));
      }
      return List.copyOf(views);
    }
  }

  public void markMilestoneSettled(long tenantId, long milestoneId, BigDecimal paidAmount, int expectedVersion)
      throws SQLException {
    inTx((session, mapper) -> {
      if (mapper.markMilestoneSettled(tenantId, milestoneId, paidAmount, expectedVersion) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return null;
    });
  }

  public long createAndUpdateMortgage(
      long tenantId, long contractId, String bankCode, String bankName, BigDecimal loanAmount,
      int termMonths, long escrowAccountId, String status) throws SQLException {
    long id = idGenerator.getAsLong();
    String no = "MTG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    LocalDateTime nowDt = toUtc(clock.instant());
    BigDecimal disbursed = "DISBURSED".equalsIgnoreCase(status) ? loanAmount : BigDecimal.ZERO;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(SalePresaleMapper.class).insertMortgageApplication(
          id, tenantId, no, contractId, bankCode.trim(), bankName.trim(),
          loanAmount, termMonths, escrowAccountId, disbursed, status.trim().toUpperCase(), nowDt);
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
    LocalDateTime nowDt = toUtc(now);
    SaleContractEntity pre;
    try (SqlSession readSession = sqlSessionFactory.openSession(true)) {
      pre = readSession.getMapper(SalePresaleMapper.class).findContractForTitleTransfer(tenantId, contractId);
    }
    if (pre == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    int expectedContractVer = pre.getVersion() == null ? 0 : pre.getVersion();
    inTx((session, mapper) -> {
      // Execute CAS UPDATE FIRST inside the TX (before any SELECT opens MySQL RR's MVCC ReadView)
      // so concurrent settleAreaDifference cannot slip an unsettled milestone past the closing gates (P1-17).
      if (mapper.markContractTitleTransferred(tenantId, contractId, expectedContractVer, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      SaleContractEntity c = mapper.findContractForTitleTransfer(tenantId, contractId);
      if (c == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      String paymentMethod = c.getPaymentMethod();
      String contractNo = c.getContractNo();
      long buyerCustomerId = c.getCustomerId();

      boolean allMilestonesSettled = mapper.countUnsettledMilestones(tenantId, contractId) == 0;
      boolean mortgageRequired = "MORTGAGE".equals(paymentMethod);
      boolean mortgageDisbursed = !mortgageRequired || mapper.countDisbursedMortgages(tenantId, contractId) > 0;
      boolean areaDiffSettled = mapper.countSettledAreaSettlements(tenantId, contractId) > 0;
      String filingStatus = mapper.findLatestFilingStatus(tenantId, contractId);

      SalePresaleDomain.validateTitleTransferGates(
          allMilestonesSettled, mortgageRequired, mortgageDisbursed,
          areaDiffSettled, deedTaxCleared, maintenanceFundCleared, filingStatus);

      mapper.insertTitleTransfer(
          transferId, tenantId, transferNo, contractId,
          LocalDate.ofInstant(now, ZoneOffset.UTC),
          deedTaxCleared ? 1 : 0, maintenanceFundCleared ? 1 : 0, mortgageDisbursed ? 1 : 0,
          certNo, nowDt);
      mapper.markInventorySoldByContract(tenantId, contractId, nowDt);
      for (Long unitId : mapper.listContractResourceUnitIds(tenantId, contractId)) {
        enqueueTitleTransferred(
            session, tenantId, contractId, contractNo, unitId, buyerCustomerId, certNo,
            expectedContractVer + 1L, now);
      }
      appendAudit(session, tenantId, operatorId, "SALE_TRANSFER", transferId, "TITLE_TRANSFERRED",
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
    LocalDateTime nowDt = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(SalePresaleMapper.class).insertCancellation(
          id, tenantId, no, sourceType.trim().toUpperCase(), sourceId, reasonCode.trim().toUpperCase(),
          applicantId,
          refundableAmount == null ? BigDecimal.ZERO : refundableAmount,
          forfeitedDeposit == null ? BigDecimal.ZERO : forfeitedDeposit,
          penaltyAmount == null ? BigDecimal.ZERO : penaltyAmount,
          nowDt);
    }
    return id;
  }

  /** Approves cancellation enforcing SoD (applicant != approver) and marks paid commissions for clawback. */
  public void approveCancellation(long tenantId, long cancelId, int expectedVersion, long approverId)
      throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    inTx((session, mapper) -> {
      SaleCancellationEntity c = mapper.findCancellation(tenantId, cancelId);
      if (c == null) {
        throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
      }
      long applicantId = c.getApplicantId();
      String sourceType = c.getSourceType();
      long sourceId = c.getSourceId();
      SalePresaleDomain.validateCancellationSod(applicantId, approverId);
      if (mapper.approveCancellation(tenantId, cancelId, approverId, expectedVersion, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if ("CONTRACT".equals(sourceType)) {
        mapper.markCommissionsClawbackPending(tenantId, sourceId);
      }
      appendAudit(session, tenantId, approverId, "SALE_CANCELLATION", cancelId, "CANCELLATION_APPROVED",
          "{\"status\":\"PENDING_APPROVAL\"}", "{\"status\":\"APPROVED\"}", null, now);
      return null;
    });
  }

  public CommissionView accrueCommission(
      long tenantId, long contractId, String channelType, long supplierId,
      BigDecimal baseAmount, BigDecimal rate, String triggerStage, String initialStatus) throws SQLException {
    long id = idGenerator.getAsLong();
    String no = "COM-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    BigDecimal gross = baseAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    String status = (initialStatus == null || initialStatus.isBlank()) ? "ACCRUED" : initialStatus.trim().toUpperCase();
    Instant now = clock.instant();
    inTx((session, mapper) -> {
      mapper.insertCommission(
          id, tenantId, no, contractId, channelType.trim().toUpperCase(),
          supplierId, baseAmount, rate, gross, triggerStage.trim().toUpperCase(), status);
      if ("ELIGIBLE".equals(status)) {
        enqueueCommissionEligible(session, tenantId, id, supplierId, gross, 1L, now);
      }
      return null;
    });
    return new CommissionView(id, no, contractId, supplierId, gross, BigDecimal.ZERO, triggerStage, status);
  }

  public void markCommissionEligible(long tenantId, long commissionId, int expectedVersion, long operatorId)
      throws SQLException {
    Instant now = clock.instant();
    inTx((session, mapper) -> {
      SaleCommissionRecordEntity c = mapper.findAccruedCommission(tenantId, commissionId);
      if (c == null) {
        throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
      }
      long supplierId = c.getBeneficiarySupplierId();
      BigDecimal gross = c.getGrossCommission();
      if (mapper.markCommissionEligible(tenantId, commissionId, expectedVersion) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      enqueueCommissionEligible(session, tenantId, commissionId, supplierId, gross, expectedVersion + 1L, now);
      appendAudit(session, tenantId, operatorId, "SALE_COMMISSION", commissionId, "COMMISSION_ELIGIBLE",
          "{\"status\":\"ACCRUED\"}", "{\"status\":\"ELIGIBLE\"}", null, now);
      return null;
    });
  }

  /** Strictly tenant-and-customer-scoped read view for {@code GET /api/app/v1/sales/progress}. */
  public List<AppSaleProgressView> listCustomerSaleProgress(long tenantId, long customerUserId) throws SQLException {
    List<AppSaleProgressView> items = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      SalePresaleMapper mapper = session.getMapper(SalePresaleMapper.class);
      for (SaleContractEntity r : mapper.listCustomerContracts(tenantId, customerUserId)) {
        long cid = r.getId();
        long escrowId = r.getEscrowAccountId();
        String filing = mapper.findLatestFilingStatus(tenantId, cid);
        String area = mapper.findLatestAreaSettlementStatus(tenantId, cid);
        String escrow = mapper.findEscrowAccountStatus(tenantId, escrowId);
        LocalDate delivery = r.getPlannedDeliveryDate();
        items.add(new AppSaleProgressView(
            r.getContractNo(),
            r.getStatus(),
            filing == null ? "NOT_SUBMITTED" : filing,
            area == null ? "PENDING" : area,
            escrow == null ? "UNKNOWN" : escrow,
            delivery == null ? "" : delivery.toString()));
      }
    }
    return List.copyOf(items);
  }

  /** Reconciles {@code UNKNOWN} online filings outside DB TX; never blind-retries or fabricates {@code FILED}. */
  public int reconcileUnknownFilings(SaleFilingProviderPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Object[]> rows = new ArrayList<>();
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (SaleOnlineFilingEntity r : session.getMapper(SalePresaleMapper.class).listUnknownFilings(limit)) {
        rows.add(new Object[]{r.getTenantId(), r.getId(), r.getFilingRequestNo(), r.getVersion()});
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
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      for (SaleMortgageApplicationEntity r : session.getMapper(SalePresaleMapper.class).listUnknownMortgages(limit)) {
        rows.add(new Object[]{
            r.getTenantId(), r.getId(), r.getMortgageNo(), r.getProviderRef(), r.getVersion()});
      }
    }
    int resolved = 0;
    LocalDateTime nowDt = toUtc(clock.instant());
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
        BigDecimal disbursed = "DISBURSED".equals(norm) && outcome.disbursedAmount() != null
            ? outcome.disbursedAmount() : BigDecimal.ZERO;
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
          if (session.getMapper(SalePresaleMapper.class).resolveUnknownMortgage(
              tenantId, mortgageId, version, norm, disbursed, outcome.bankRef(), nowDt) == 1) {
            resolved++;
          }
        }
      }
    }
    return resolved;
  }

  public boolean hasFutureLease(long tenantId, long resourceUnitId, Instant after) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(SalePresaleMapper.class)
          .hasFutureActiveLease(tenantId, resourceUnitId, toUtc(after)) != null;
    }
  }

  private void enqueueSaleBillingRequested(
      SqlSession session, long tenantId, long contractId, long customerId, long milestoneId,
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
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-agreement", evt);
  }

  private void enqueueTitleTransferred(
      SqlSession session, long tenantId, long contractId, String contractNo, long resourceUnitId,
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
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-agreement", evt);
  }

  private void enqueueCommissionEligible(
      SqlSession session, long tenantId, long commissionId, long supplierId,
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
    outboxStore.enqueue(session.getConnection(), internalContextProvider.context(), "alop-agreement", evt);
  }

  private static void ensurePermitActive(SalePresaleMapper mapper, long tenantId, long permitId) {
    String status = mapper.findPermitStatus(tenantId, permitId);
    if (!"ACTIVE".equals(status)) {
      throw new BusinessException(SalePresaleDomain.SALE_INVALID_STATE);
    }
  }

  private static void lockInventoryGuard(
      SalePresaleMapper mapper, long tenantId, long unitId, long subId, LocalDateTime nowDt) throws SQLException {
    SaleInventoryGuardEntity guard = mapper.findInventoryGuard(tenantId, unitId);
    if (guard == null) {
      try {
        mapper.insertInventoryGuardReserved(tenantId, unitId, subId, nowDt);
      } catch (PersistenceException dup) {
        if (dup.getCause() instanceof SQLException sqlEx
            && (sqlEx.getErrorCode() == 1062 || "23505".equals(sqlEx.getSQLState()))) {
          throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
        }
        throw dup;
      }
      return;
    }
    String status = guard.getSaleStatus();
    int version = guard.getVersion();
    if (!"FOR_SALE".equals(status)) {
      throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
    }
    if (mapper.reserveInventoryGuard(tenantId, unitId, subId, version, nowDt) != 1) {
      throw new BusinessException(SalePresaleDomain.SALE_UNIT_ALREADY_RESERVED);
    }
  }

  private void appendAudit(
      SqlSession session, long tenantId, long operatorId, String bizType, long bizId,
      String action, String beforeJson, String afterJson, String reason, Instant now) throws SQLException {
    if (auditLogWriter != null) {
      auditLogWriter.append(session.getConnection(), AuditLogEntry.simple(
          tenantId, operatorId, bizType, bizId, action, beforeJson, afterJson, reason, null, now));
    }
  }

  @FunctionalInterface
  private interface TxAction<T> {
    T run(SqlSession session, SalePresaleMapper mapper) throws SQLException;
  }

  private <T> T inTx(TxAction<T> action) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      java.sql.Connection conn = session.getConnection();
      boolean switchedAutoCommit = false;
      boolean committed = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          switchedAutoCommit = true;
        }
        T result = action.run(session, session.getMapper(SalePresaleMapper.class));
        if (switchedAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        committed = true;
        return result;
      } finally {
        if (!committed) {
          try {
            if (switchedAutoCommit) {
              conn.rollback();
            } else {
              session.rollback();
            }
          } catch (SQLException ignored) {
          }
        }
        if (switchedAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
        }
      }
    }
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
