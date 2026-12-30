package cc.ivera.alop.agreement.application.service;

import cc.ivera.alop.agreement.infrastructure.persistence.entity.AgreementRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.HandoverItemRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.HandoverOrderRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.PrelistingRecordRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.RenewalBiddingEntryRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.entity.RenewalPriorityRowEntity;
import cc.ivera.alop.agreement.infrastructure.persistence.mapper.AgreementMapper;
import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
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
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free optimistic-CAS service covering:
 * 1. Move-out handover inspection & utility meter readings (handover_order / handover_item)
 * 2. Lease renewal decision window (renewal_priority)
 * 3. 90-day pre-listing on declined renewal with incumbent retaining full bidding eligibility
 *    (prelisting_record / renewal_bidding_entry + Outbox agreement.prelisting.published.v1)
 */
public class AgreementRenewalAndHandoverService {

  public static final int PRELIST_WINDOW_DAYS = 90;

  public static final ErrorDefinition AGREEMENT_NOT_FOUND =
      new ErrorDefinition("AGREEMENT_NOT_FOUND", 404, false, "Agreement not found");
  public static final ErrorDefinition HANDOVER_NOT_FOUND =
      new ErrorDefinition("HANDOVER_NOT_FOUND", 404, false, "Handover order not found");
  public static final ErrorDefinition HANDOVER_ALREADY_COMPLETED =
      new ErrorDefinition("HANDOVER_ALREADY_COMPLETED", 409, false, "Handover order is already completed");
  public static final ErrorDefinition HANDOVER_INVALID_STATE =
      new ErrorDefinition("HANDOVER_INVALID_STATE", 409, false,
          "Only IN_PROGRESS or PENDING_CONFIRMATION handover orders can be confirmed");
  public static final ErrorDefinition PRELIST_NOT_FOUND =
      new ErrorDefinition("PRELIST_NOT_FOUND", 404, false, "Pre-listing record not found");
  public static final ErrorDefinition BID_NOT_FOUND =
      new ErrorDefinition("BID_NOT_FOUND", 404, false, "Bidding entry not found");
  public static final ErrorDefinition INVALID_METER_READING =
      new ErrorDefinition("INVALID_METER_READING", 400, false,
          "After reading must be greater than or equal to before reading");
  public static final ErrorDefinition PRELIST_TOO_EARLY_BEFORE_90_DAYS =
      new ErrorDefinition("PRELIST_TOO_EARLY_BEFORE_90_DAYS", 409, false,
          "Pre-listing is only allowed within 90 days before agreement expiry");
  public static final ErrorDefinition AGREEMENT_ALREADY_EXPIRED =
      new ErrorDefinition("AGREEMENT_ALREADY_EXPIRED", 409, false,
          "Agreement has already expired; publish regular listing instead");
  public static final ErrorDefinition RENEWAL_NOT_DECLINED =
      new ErrorDefinition("RENEWAL_NOT_DECLINED", 409, false,
          "Incumbent tenant must decline renewal before early pre-listing");
  public static final ErrorDefinition PRELIST_ALREADY_EXISTS =
      new ErrorDefinition("PRELIST_ALREADY_EXISTS", 409, false,
          "A pre-listing record already exists for this agreement");
  public static final ErrorDefinition PRELIST_LOCKED_DECISION =
      new ErrorDefinition("PRELIST_LOCKED_DECISION", 409, false,
          "Cannot change renewal decision after pre-listing has been published; submit a competing bid instead");
  public static final ErrorDefinition PRELIST_NOT_OPEN =
      new ErrorDefinition("PRELIST_NOT_OPEN", 409, false,
          "Pre-listing is not open for bidding");
  public static final ErrorDefinition INCUMBENT_BID_FORBIDDEN =
      new ErrorDefinition("INCUMBENT_BID_FORBIDDEN", 403, false,
          "Incumbent bidding is disabled for this pre-listing");
  public static final ErrorDefinition PRELIST_NOT_AWARDED =
      new ErrorDefinition("PRELIST_NOT_AWARDED", 409, false,
          "Pre-listing must be AWARDED before generating a new agreement draft");

  public static final String PRELISTING_CLOSED_EVENT = "agreement.prelisting.closed.v1";

  private static final Set<String> VALID_DECISIONS = Set.of("RENEW_REQUESTED", "DECLINED");
  private static final Set<String> VALID_BIDDER_TYPES = Set.of("INCUMBENT", "PROSPECT");
  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(15);

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;

  public AgreementRenewalAndHandoverService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null, null);
  }

  public AgreementRenewalAndHandoverService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AgreementMapper.class),
            List.of("mapper/AgreementMapper.xml")),
        idGenerator,
        clock,
        outboxStore,
        internalContextProvider,
        auditLogWriter);
  }

  public AgreementRenewalAndHandoverService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
    this.auditLogWriter = auditLogWriter;
  }

  public record HandoverOrderView(
      long id, String handoverNo, long agreementId, String handoverType,
      Instant plannedAt, Instant completedAt, String status, Long signedFileId) {}

  public record HandoverItemView(
      long id, long handoverOrderId, String itemType, String itemName,
      String beforeValue, String afterValue, BigDecimal amount, Long evidenceFileId) {}

  public record RenewalPriorityView(
      long id, long agreementId, long customerId, long resourceUnitId,
      Instant priorityStart, Instant priorityEnd, String priorityMode,
      String status, Instant decisionAt, Long decisionBy, String decisionReason) {}

  public record PrelistingView(
      long id, long agreementId, Long renewalPriorityId, long resourceUnitId,
      String listingNo, BigDecimal askingMonthlyRent, String currency,
      LocalDate availableFromDate, LocalDate earliestPrelistDate,
      boolean incumbentCanBid, String status, Long winningBidId,
      Long publishedBy, Instant publishedAt, String remark, int version) {}

  public record BiddingEntryView(
      long id, long prelistingId, long agreementId, String bidderType,
      long bidderCustomerId, String bidderName, BigDecimal bidMonthlyRent,
      int proposedTermMonths, String currency, String remark, String status,
      int version, Instant createdAt) {}

  public record AwardedDraftResult(
      long agreementId, String agreementNo, String agreementType, long customerId,
      long resourceUnitId, Instant startTime, Instant endTime, String currency,
      BigDecimal totalAmount, BigDecimal depositAmount, String status,
      boolean idempotentReplay) {}

  public record RenewalOverviewView(
      long agreementId, String agreementNo, long customerId, String agreementStatus,
      String currency, Instant endTime, LocalDate earliestPrelistDate,
      LocalDate availableFromDate, long daysUntilExpiry, boolean inPrelistWindow,
      boolean canPrelist, boolean incumbentCanBid, String prelistBlockReason,
      RenewalPriorityView renewalPriority, PrelistingView prelisting,
      List<BiddingEntryView> bids) {}

  // ---- Handover & meter readings ----

  public List<HandoverOrderView> listHandoversByAgreement(long tenantId, long agreementId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AgreementMapper.class)
          .listHandoversByAgreement(tenantId, agreementId).stream()
          .map(AgreementRenewalAndHandoverService::mapHandover)
          .toList();
    }
  }

  public HandoverOrderView createMoveOutHandoverIfMissing(long tenantId, long agreementId) throws SQLException {
    Instant now = clock.instant();
    return inLocalTransaction((mapper, conn) -> {
      AgreementRowEntity ag = mapper.findAgreement(tenantId, agreementId);
      if (ag == null) {
        throw new BusinessException(AGREEMENT_NOT_FOUND);
      }
      List<HandoverOrderRowEntity> existing = mapper.listHandoversByAgreement(tenantId, agreementId);
      for (HandoverOrderRowEntity row : existing) {
        if ("MOVE_OUT".equals(row.getHandoverType())) {
          return mapHandover(row);
        }
      }
      long id = idGenerator.getAsLong();
      String handoverNo = "HO-OUT-" + agreementId;
      try {
        mapper.insertMoveOutHandover(id, tenantId, handoverNo, agreementId, toUtc(now));
      } catch (RuntimeException dupEx) {
        if (isDuplicateKey(dupEx)) {
          for (HandoverOrderRowEntity row : mapper.listHandoversByAgreement(tenantId, agreementId)) {
            if ("MOVE_OUT".equals(row.getHandoverType())) {
              return mapHandover(row);
            }
          }
        }
        throw dupEx;
      }
      return new HandoverOrderView(id, handoverNo, agreementId, "MOVE_OUT", now, null, "IN_PROGRESS", null);
    });
  }

  public List<HandoverItemView> listHandoverItems(long tenantId, long handoverOrderId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(AgreementMapper.class)
          .listHandoverItemsByOrder(tenantId, handoverOrderId).stream()
          .map(AgreementRenewalAndHandoverService::mapHandoverItem)
          .toList();
    }
  }

  public HandoverItemView addHandoverItem(
      long tenantId, long handoverOrderId, String itemType, String itemName,
      String beforeValue, String afterValue, BigDecimal unitPrice, BigDecimal explicitAmount,
      Long evidenceFileId) throws SQLException {
    if (itemType == null || itemType.isBlank() || itemName == null || itemName.isBlank()) {
      throw new IllegalArgumentException("itemType and itemName are required");
    }
    String normType = itemType.trim().toUpperCase(Locale.ROOT);
    String normName = itemName.trim();
    String normBefore = trimOrNull(beforeValue);
    String normAfter = trimOrNull(afterValue);
    BigDecimal computedAmount = computeHandoverItemAmount(normBefore, normAfter, unitPrice, explicitAmount);

    return inLocalTransaction((mapper, conn) -> {
      HandoverOrderRowEntity order = mapper.findHandoverOrderById(tenantId, handoverOrderId);
      if (order == null) {
        throw new BusinessException(HANDOVER_NOT_FOUND);
      }
      if ("COMPLETED".equals(order.getStatus())) {
        throw new BusinessException(HANDOVER_ALREADY_COMPLETED);
      }
      long id = idGenerator.getAsLong();
      int inserted = mapper.insertHandoverItemRow(
          id, tenantId, handoverOrderId, normType, normName,
          normBefore, normAfter, computedAmount, evidenceFileId);
      if (inserted != 1) {
        throw new BusinessException(HANDOVER_ALREADY_COMPLETED);
      }
      return new HandoverItemView(
          id, handoverOrderId, normType, normName,
          normBefore, normAfter, computedAmount, evidenceFileId);
    });
  }

  public HandoverOrderView confirmHandoverByCustomer(
      long tenantId, long handoverId, long customerId, Long signedFileId, String remark)
      throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    String normRemark = trimOrNull(remark);
    return inLocalTransaction((mapper, conn) -> {
      HandoverOrderRowEntity existing = mapper.findMyHandover(tenantId, handoverId, customerId);
      if (existing == null) {
        throw new BusinessException(HANDOVER_NOT_FOUND);
      }
      String curStatus = existing.getStatus();
      if ("COMPLETED".equals(curStatus)) {
        throw new BusinessException(HANDOVER_ALREADY_COMPLETED);
      }
      if (!"IN_PROGRESS".equals(curStatus) && !"PENDING_CONFIRMATION".equals(curStatus)) {
        throw new BusinessException(HANDOVER_INVALID_STATE);
      }
      if (mapper.confirmHandoverCas(tenantId, handoverId, nowDt, signedFileId) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      HandoverOrderRowEntity updated = mapper.findHandoverOrderById(tenantId, handoverId);
      if (auditLogWriter != null) {
        String beforeJson = "{\"status\":\"" + escapeJson(curStatus) + "\"}";
        String afterJson = "{\"status\":\"COMPLETED\",\"completedAt\":\"" + now
            + "\",\"signedFileId\":" + (updated.getSignedFileId() == null ? "null" : updated.getSignedFileId()) + "}";
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, customerId, "HANDOVER_ORDER", handoverId,
            "HANDOVER_CONFIRMED_BY_TENANT",
            beforeJson, afterJson,
            normRemark != null ? normRemark : "租客核对水电抄表并在线确认交接单",
            null, now));
      }
      return mapHandover(updated);
    });
  }

  static BigDecimal computeHandoverItemAmount(
      String beforeValue, String afterValue, BigDecimal unitPrice, BigDecimal explicitAmount) {
    if (unitPrice != null && unitPrice.compareTo(BigDecimal.ZERO) > 0) {
      if (beforeValue == null || afterValue == null) {
        throw new IllegalArgumentException("beforeValue and afterValue are required when unitPrice is supplied");
      }
      BigDecimal before;
      BigDecimal after;
      try {
        before = new BigDecimal(beforeValue);
        after = new BigDecimal(afterValue);
      } catch (NumberFormatException ex) {
        throw new IllegalArgumentException("Meter readings must be numeric when unitPrice is supplied");
      }
      if (after.compareTo(before) < 0) {
        throw new BusinessException(INVALID_METER_READING);
      }
      return after.subtract(before).multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
    }
    if (explicitAmount != null) {
      if (explicitAmount.compareTo(BigDecimal.ZERO) < 0) {
        throw new IllegalArgumentException("amount must be non-negative");
      }
      return explicitAmount.setScale(2, RoundingMode.HALF_UP);
    }
    return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  }

  // ---- Renewal decision, 90-day pre-listing, and competitive bidding ----

  public RenewalOverviewView getRenewalOverview(long tenantId, long agreementId) {
    LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      AgreementRowEntity ag = mapper.findAgreement(tenantId, agreementId);
      if (ag == null) {
        throw new BusinessException(AGREEMENT_NOT_FOUND);
      }
      RenewalPriorityRowEntity rp = mapper.findLatestRenewalPriority(tenantId, agreementId);
      PrelistingRecordRowEntity pl = mapper.findPrelistingByAgreement(tenantId, agreementId);
      List<BiddingEntryView> bids = pl == null
          ? List.of()
          : mapper.listBidsByPrelisting(tenantId, pl.getId()).stream()
              .map(AgreementRenewalAndHandoverService::mapBid)
              .toList();

      LocalDate endDate = ag.getEndTime() == null ? today : ag.getEndTime().toLocalDate();
      LocalDate earliestPrelist = endDate.minusDays(PRELIST_WINDOW_DAYS);
      LocalDate availableFrom = endDate.plusDays(1);
      long daysUntilExpiry = ChronoUnit.DAYS.between(today, endDate);
      boolean inWindow = !today.isBefore(earliestPrelist) && !today.isAfter(endDate);
      boolean declined = rp != null && "DECLINED".equals(rp.getStatus());

      String blockReason = null;
      if (pl != null) {
        blockReason = "ALREADY_PRELISTED";
      } else if (today.isBefore(earliestPrelist)) {
        blockReason = "BEFORE_90_DAYS_WINDOW";
      } else if (today.isAfter(endDate)) {
        blockReason = "ALREADY_EXPIRED";
      } else if (!declined) {
        blockReason = "RENEWAL_NOT_DECLINED";
      }

      boolean canPrelist = blockReason == null;
      boolean incumbentCanBid = pl == null || Boolean.TRUE.equals(pl.getIncumbentCanBid());

      return new RenewalOverviewView(
          ag.getId(), ag.getAgreementNo(), ag.getCustomerId(), ag.getStatus(),
          ag.getCurrency() == null ? "CNY" : ag.getCurrency(),
          toInstant(ag.getEndTime()), earliestPrelist, availableFrom,
          daysUntilExpiry, inWindow, canPrelist, incumbentCanBid, blockReason,
          rp == null ? null : mapRenewalPriority(rp),
          pl == null ? null : mapPrelisting(pl),
          bids);
    }
  }

  public RenewalPriorityView openRenewalWindow(
      long tenantId, long agreementId, String priorityMode, Integer windowDays) throws SQLException {
    int days = (windowDays == null || windowDays <= 0) ? PRELIST_WINDOW_DAYS : windowDays;
    String normMode = (priorityMode == null || priorityMode.isBlank())
        ? "MATCH_OFFER" : priorityMode.trim().toUpperCase(Locale.ROOT);
    Instant now = clock.instant();
    return inLocalTransaction((mapper, conn) -> {
      AgreementRowEntity ag = mapper.findAgreement(tenantId, agreementId);
      if (ag == null) {
        throw new BusinessException(AGREEMENT_NOT_FOUND);
      }
      RenewalPriorityRowEntity existing = mapper.findLatestRenewalPriority(tenantId, agreementId);
      if (existing != null) {
        return mapRenewalPriority(existing);
      }
      long resourceUnitId = resolveResourceUnitId(mapper, tenantId, agreementId);
      LocalDateTime endDt = ag.getEndTime() != null ? ag.getEndTime() : toUtc(now).plusDays(days);
      LocalDateTime startDt = endDt.minusDays(days);
      long id = idGenerator.getAsLong();
      mapper.insertRenewalPriorityRow(
          id, tenantId, agreementId, ag.getCustomerId(), resourceUnitId,
          startDt, endDt, normMode, "OPEN");
      return mapRenewalPriority(mapper.findLatestRenewalPriority(tenantId, agreementId));
    });
  }

  public RenewalPriorityView recordRenewalDecision(
      long tenantId, long agreementId, String decision, String reason, long actorUserId)
      throws SQLException {
    String normDecision = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
    if (!VALID_DECISIONS.contains(normDecision)) {
      throw new IllegalArgumentException("decision must be RENEW_REQUESTED or DECLINED");
    }
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      AgreementRowEntity ag = mapper.findAgreement(tenantId, agreementId);
      if (ag == null) {
        throw new BusinessException(AGREEMENT_NOT_FOUND);
      }
      PrelistingRecordRowEntity pl = mapper.findPrelistingByAgreement(tenantId, agreementId);
      if (pl != null) {
        throw new BusinessException(PRELIST_LOCKED_DECISION);
      }
      RenewalPriorityRowEntity rp = mapper.findLatestRenewalPriority(tenantId, agreementId);
      if (rp == null) {
        long resourceUnitId = resolveResourceUnitId(mapper, tenantId, agreementId);
        LocalDateTime endDt = ag.getEndTime() != null ? ag.getEndTime() : nowDt.plusDays(PRELIST_WINDOW_DAYS);
        LocalDateTime startDt = endDt.minusDays(PRELIST_WINDOW_DAYS);
        long id = idGenerator.getAsLong();
        mapper.insertRenewalPriorityRow(
            id, tenantId, agreementId, ag.getCustomerId(), resourceUnitId,
            startDt, endDt, "MATCH_OFFER", "OPEN");
        rp = mapper.findLatestRenewalPriority(tenantId, agreementId);
      }
      if (!normDecision.equals(rp.getStatus())) {
        if (mapper.updateRenewalPriorityDecision(
            tenantId, rp.getId(), rp.getStatus(), normDecision, nowDt, actorUserId, trimOrNull(reason)) != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "RENEWAL_PRIORITY", rp.getId(),
            "RENEWAL_DECISION_" + normDecision,
            "{\"status\":\"" + rp.getStatus() + "\"}",
            "{\"status\":\"" + normDecision + "\",\"incumbentCanBid\":true}",
            reason != null && !reason.isBlank() ? reason : "续租意向登记（不续租预挂网后仍保留原租户竞租资格）",
            null, now));
      }
      return mapRenewalPriority(mapper.findLatestRenewalPriority(tenantId, agreementId));
    });
  }

  public PrelistingView publishPreListing(
      long tenantId, long agreementId, BigDecimal askingMonthlyRent, String remark, long actorUserId)
      throws SQLException {
    if (askingMonthlyRent == null || askingMonthlyRent.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("askingMonthlyRent must be positive");
    }
    BigDecimal normRent = askingMonthlyRent.setScale(2, RoundingMode.HALF_UP);
    Instant now = clock.instant();
    LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
    LocalDateTime nowDt = toUtc(now);

    return inLocalTransaction((mapper, conn) -> {
      AgreementRowEntity ag = mapper.findAgreement(tenantId, agreementId);
      if (ag == null) {
        throw new BusinessException(AGREEMENT_NOT_FOUND);
      }
      if (mapper.findPrelistingByAgreement(tenantId, agreementId) != null) {
        throw new BusinessException(PRELIST_ALREADY_EXISTS);
      }
      LocalDate endDate = ag.getEndTime() == null ? today : ag.getEndTime().toLocalDate();
      LocalDate earliestPrelist = endDate.minusDays(PRELIST_WINDOW_DAYS);
      if (today.isBefore(earliestPrelist)) {
        throw new BusinessException(PRELIST_TOO_EARLY_BEFORE_90_DAYS);
      }
      if (today.isAfter(endDate)) {
        throw new BusinessException(AGREEMENT_ALREADY_EXPIRED);
      }
      RenewalPriorityRowEntity rp = mapper.findLatestRenewalPriority(tenantId, agreementId);
      if (rp == null || !"DECLINED".equals(rp.getStatus())) {
        throw new BusinessException(RENEWAL_NOT_DECLINED);
      }
      // Atomically lock renewal_priority DECLINED -> PRE_LISTED in the same TX so concurrent
      // renewal acceptance vs pre-listing publication are strictly mutually exclusive (P1-15).
      if (mapper.updateRenewalPriorityDecision(
          tenantId, rp.getId(), "DECLINED", "PRE_LISTED", nowDt, actorUserId,
          trimOrNull(remark) != null ? trimOrNull(remark) : "预挂网锁定") != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }

      long resourceUnitId = resolveResourceUnitId(mapper, tenantId, agreementId);
      long prelistId = idGenerator.getAsLong();
      String listingNo = "PRE-" + agreementId + "-" + (prelistId % 10000);
      LocalDate availableFrom = endDate.plusDays(1);
      String currency = ag.getCurrency() == null ? "CNY" : ag.getCurrency();
      try {
        mapper.insertPrelistingRecord(
            prelistId, tenantId, agreementId, rp.getId(), resourceUnitId,
            listingNo, normRent, currency, availableFrom, earliestPrelist,
            1, actorUserId, nowDt, trimOrNull(remark));
      } catch (RuntimeException dupEx) {
        if (isDuplicateKey(dupEx)) {
          throw new BusinessException(PRELIST_ALREADY_EXISTS);
        }
        throw dupEx;
      }

      if (outboxStore != null && internalContextProvider != null) {
        String eventId = "evt-" + UUID.randomUUID();
        String payload = "{\"eventId\":\"" + eventId
            + "\",\"eventType\":\"agreement.prelisting.published.v1\",\"eventVersion\":\"1.0\""
            + ",\"aggregateType\":\"Prelisting\",\"aggregateId\":\"" + prelistId
            + "\",\"aggregateVersion\":0"
            + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
            + "\",\"occurredAt\":\"" + now
            + "\",\"data\":{\"prelistingId\":" + prelistId
            + ",\"listingNo\":\"" + escapeJson(listingNo)
            + "\",\"agreementId\":" + agreementId
            + ",\"agreementNo\":\"" + escapeJson(ag.getAgreementNo())
            + "\",\"resourceUnitId\":" + resourceUnitId
            + ",\"askingMonthlyRent\":\"" + normRent.toPlainString()
            + "\",\"currency\":\"" + escapeJson(currency)
            + "\",\"availableFromDate\":\"" + availableFrom
            + "\",\"incumbentCanBid\":true}}";
        OutboxEvent evt = new OutboxEvent(
            idGenerator.getAsLong(), tenantId, eventId, "Prelisting",
            Long.toString(prelistId), 0L, "agreement.prelisting.published.v1", "1.0", payload);
        outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
      }

      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "PRELISTING", prelistId, "PRELISTING_PUBLISHED",
            "{\"renewalStatus\":\"DECLINED\"}",
            "{\"listingNo\":\"" + listingNo + "\",\"askingMonthlyRent\":\"" + normRent.toPlainString()
                + "\",\"availableFromDate\":\"" + availableFrom + "\",\"incumbentCanBid\":true}",
            remark != null && !remark.isBlank() ? remark : "到期前90天内不续租提前预挂网（保留原租户竞租资格）",
            null, now));
      }
      return mapPrelisting(mapper.findPrelistingByAgreement(tenantId, agreementId));
    });
  }

  public BiddingEntryView submitBid(
      long tenantId, long agreementId, String bidderType, Long bidderCustomerId,
      String bidderName, BigDecimal bidMonthlyRent, Integer proposedTermMonths,
      String remark, long actorUserId) throws SQLException {
    String normType = bidderType == null ? "" : bidderType.trim().toUpperCase(Locale.ROOT);
    if (!VALID_BIDDER_TYPES.contains(normType)) {
      throw new IllegalArgumentException("bidderType must be INCUMBENT or PROSPECT");
    }
    if (bidMonthlyRent == null || bidMonthlyRent.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("bidMonthlyRent must be positive");
    }
    int termMonths = (proposedTermMonths == null || proposedTermMonths <= 0) ? 12 : proposedTermMonths;
    BigDecimal normRent = bidMonthlyRent.setScale(2, RoundingMode.HALF_UP);
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);

    return inLocalTransaction((mapper, conn) -> {
      AgreementRowEntity ag = mapper.findAgreement(tenantId, agreementId);
      if (ag == null) {
        throw new BusinessException(AGREEMENT_NOT_FOUND);
      }
      PrelistingRecordRowEntity pl = mapper.findPrelistingByAgreement(tenantId, agreementId);
      if (pl == null) {
        throw new BusinessException(PRELIST_NOT_FOUND);
      }
      if (!"PRE_LISTED".equals(pl.getStatus())) {
        throw new BusinessException(PRELIST_NOT_OPEN);
      }
      long resolvedCustomerId;
      String resolvedName;
      if ("INCUMBENT".equals(normType)) {
        if (!Boolean.TRUE.equals(pl.getIncumbentCanBid())) {
          throw new BusinessException(INCUMBENT_BID_FORBIDDEN);
        }
        resolvedCustomerId = ag.getCustomerId();
        resolvedName = (bidderName == null || bidderName.isBlank())
            ? "原租户 #" + resolvedCustomerId : bidderName.trim();
      } else {
        if (bidderCustomerId == null || bidderCustomerId <= 0) {
          throw new IllegalArgumentException("bidderCustomerId is required for PROSPECT bidder");
        }
        if (bidderName == null || bidderName.isBlank()) {
          throw new IllegalArgumentException("bidderName is required for PROSPECT bidder");
        }
        resolvedCustomerId = bidderCustomerId;
        resolvedName = bidderName.trim();
      }
      long bidId = idGenerator.getAsLong();
      int inserted = mapper.insertRenewalBid(
          bidId, tenantId, pl.getId(), agreementId, normType, resolvedCustomerId,
          resolvedName, normRent, termMonths, pl.getCurrency(), trimOrNull(remark), nowDt);
      if (inserted != 1) {
        throw new BusinessException(PRELIST_NOT_OPEN);
      }
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "PRELISTING_BID", bidId, "PRELISTING_BID_SUBMITTED",
            null,
            "{\"bidderType\":\"" + normType + "\",\"bidderCustomerId\":" + resolvedCustomerId
                + ",\"bidMonthlyRent\":\"" + normRent.toPlainString() + "\",\"termMonths\":" + termMonths + "}",
            remark, null, now));
      }
      return mapBid(mapper.findBidById(tenantId, bidId));
    });
  }

  public PrelistingView awardBid(
      long tenantId, long agreementId, long bidId, int expectedPrelistVersion, long actorUserId)
      throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      PrelistingRecordRowEntity pl = mapper.findPrelistingByAgreement(tenantId, agreementId);
      if (pl == null) {
        throw new BusinessException(PRELIST_NOT_FOUND);
      }
      if (!"PRE_LISTED".equals(pl.getStatus())) {
        throw new BusinessException(PRELIST_NOT_OPEN);
      }
      RenewalBiddingEntryRowEntity bid = mapper.findBidById(tenantId, bidId);
      if (bid == null || !Objects.equals(bid.getPrelistingId(), pl.getId())) {
        throw new BusinessException(BID_NOT_FOUND);
      }
      if (!"OPEN".equals(bid.getStatus())) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if (mapper.awardPrelistingRecord(tenantId, pl.getId(), bidId, expectedPrelistVersion, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if (mapper.markBidAwarded(tenantId, bidId, bid.getVersion() == null ? 0 : bid.getVersion(), nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.markCompetingBidsOutbid(tenantId, pl.getId(), bidId, nowDt);
      enqueuePrelistingClosed(conn, tenantId, pl, expectedPrelistVersion + 1L, "AWARDED", bidId, now);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "PRELISTING", pl.getId(), "PRELISTING_BID_AWARDED",
            "{\"status\":\"PRE_LISTED\",\"version\":" + expectedPrelistVersion + "}",
            "{\"status\":\"AWARDED\",\"winningBidId\":" + bidId
                + ",\"bidderType\":\"" + bid.getBidderType()
                + "\",\"winningRent\":\"" + bid.getBidMonthlyRent().toPlainString() + "\"}",
            "预挂网竞租定标：" + bid.getBidderName(), null, now));
      }
      return mapPrelisting(mapper.findPrelistingByAgreement(tenantId, agreementId));
    });
  }

  public PrelistingView cancelPrelisting(
      long tenantId, long agreementId, int expectedPrelistVersion, String reason, long actorUserId)
      throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    String normReason = trimOrNull(reason);
    return inLocalTransaction((mapper, conn) -> {
      PrelistingRecordRowEntity pl = mapper.findPrelistingByAgreement(tenantId, agreementId);
      if (pl == null) {
        throw new BusinessException(PRELIST_NOT_FOUND);
      }
      if (!"PRE_LISTED".equals(pl.getStatus())) {
        throw new BusinessException(PRELIST_NOT_OPEN);
      }
      if (mapper.cancelPrelistingRecord(tenantId, pl.getId(), expectedPrelistVersion, normReason, nowDt) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.markAllOpenBidsWithdrawn(tenantId, pl.getId(), nowDt);
      enqueuePrelistingClosed(conn, tenantId, pl, expectedPrelistVersion + 1L, "CANCELLED", null, now);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "PRELISTING", pl.getId(), "PRELISTING_CANCELLED",
            "{\"status\":\"PRE_LISTED\",\"version\":" + expectedPrelistVersion + "}",
            "{\"status\":\"CANCELLED\",\"version\":" + (expectedPrelistVersion + 1) + "}",
            normReason != null ? normReason : "撤回预挂网并通知清除「即将可租」角标", null, now));
      }
      return mapPrelisting(mapper.findPrelistingByAgreement(tenantId, agreementId));
    });
  }

  public AwardedDraftResult createDraftFromAwardedPrelisting(
      long tenantId, long agreementId, long actorUserId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowDt = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      PrelistingRecordRowEntity pl = mapper.findPrelistingByAgreement(tenantId, agreementId);
      if (pl == null) {
        throw new BusinessException(PRELIST_NOT_FOUND);
      }
      if (!"AWARDED".equals(pl.getStatus()) || pl.getWinningBidId() == null) {
        throw new BusinessException(PRELIST_NOT_AWARDED);
      }
      String draftNo = "AGR-REN-" + pl.getListingNo();
      if (draftNo.length() > 64) {
        draftNo = draftNo.substring(0, 64);
      }
      AgreementRowEntity existing = mapper.findAgreementByNo(tenantId, draftNo);
      if (existing != null) {
        return new AwardedDraftResult(
            existing.getId(), existing.getAgreementNo(), existing.getAgreementType(),
            existing.getCustomerId(), pl.getResourceUnitId() == null ? 0L : pl.getResourceUnitId(),
            toInstant(existing.getStartTime()), toInstant(existing.getEndTime()),
            existing.getCurrency(), existing.getTotalAmount(), existing.getDepositAmount(),
            existing.getStatus(), true);
      }
      RenewalBiddingEntryRowEntity winBid = mapper.findBidById(tenantId, pl.getWinningBidId());
      if (winBid == null) {
        throw new BusinessException(BID_NOT_FOUND);
      }
      int termMonths = (winBid.getProposedTermMonths() == null || winBid.getProposedTermMonths() <= 0)
          ? 12 : winBid.getProposedTermMonths();
      LocalDate startDate = pl.getAvailableFromDate() != null
          ? pl.getAvailableFromDate() : LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(1);
      LocalDateTime startDt = startDate.atStartOfDay();
      LocalDateTime endDt = startDt.plusMonths(termMonths).minusSeconds(1);
      BigDecimal monthlyRent = winBid.getBidMonthlyRent().setScale(2, RoundingMode.HALF_UP);
      BigDecimal totalAmount = monthlyRent.multiply(BigDecimal.valueOf(termMonths)).setScale(2, RoundingMode.HALF_UP);
      BigDecimal depositAmount = monthlyRent.multiply(BigDecimal.valueOf(2)).setScale(2, RoundingMode.HALF_UP);
      String agreementType = "INCUMBENT".equals(winBid.getBidderType()) ? "RENEWAL" : "LEASE";
      String currency = pl.getCurrency() == null ? "CNY" : pl.getCurrency();
      long newAgreementId = idGenerator.getAsLong();

      try {
        mapper.insertAgreement(
            newAgreementId, tenantId, draftNo, agreementType, winBid.getBidderCustomerId(),
            pl.getId(), winBid.getId(), startDt, endDt, currency, totalAmount, depositAmount, nowDt);
      } catch (RuntimeException dupEx) {
        if (isDuplicateKey(dupEx)) {
          AgreementRowEntity raced = mapper.findAgreementByNo(tenantId, draftNo);
          if (raced != null) {
            return new AwardedDraftResult(
                raced.getId(), raced.getAgreementNo(), raced.getAgreementType(),
                raced.getCustomerId(), pl.getResourceUnitId() == null ? 0L : pl.getResourceUnitId(),
                toInstant(raced.getStartTime()), toInstant(raced.getEndTime()),
                raced.getCurrency(), raced.getTotalAmount(), raced.getDepositAmount(),
                raced.getStatus(), true);
          }
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        throw dupEx;
      }
      if ("RENEWAL".equals(agreementType)) {
        mapper.linkPreviousAgreement(tenantId, newAgreementId, agreementId);
      }
      long resourceUnitId = pl.getResourceUnitId() == null ? 0L : pl.getResourceUnitId();
      if (resourceUnitId > 0) {
        mapper.insertRenewalAgreementItem(
            idGenerator.getAsLong(), tenantId, newAgreementId, resourceUnitId, 1L,
            startDt, endDt, monthlyRent, BigDecimal.valueOf(termMonths), totalAmount);
      }
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, actorUserId, "PRELISTING", pl.getId(), "PRELISTING_DRAFT_CREATED",
            "{\"winningBidId\":" + winBid.getId() + "}",
            "{\"agreementId\":" + newAgreementId + ",\"agreementNo\":\"" + draftNo
                + "\",\"agreementType\":\"" + agreementType
                + "\",\"customerId\":" + winBid.getBidderCustomerId()
                + ",\"totalAmount\":\"" + totalAmount.toPlainString() + "\"}",
            "定标后一键生成新合同草稿：" + winBid.getBidderName(), null, now));
      }
      return new AwardedDraftResult(
          newAgreementId, draftNo, agreementType, winBid.getBidderCustomerId(),
          resourceUnitId, toInstant(startDt), toInstant(endDt),
          currency, totalAmount, depositAmount, "DRAFT", false);
    });
  }

  private void enqueuePrelistingClosed(
      Connection conn, long tenantId, PrelistingRecordRowEntity pl, long aggregateVersion,
      String closeReason, Long winningBidId, Instant now) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + UUID.randomUUID();
    long resourceUnitId = pl.getResourceUnitId() == null ? 0L : pl.getResourceUnitId();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"" + PRELISTING_CLOSED_EVENT + "\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Prelisting\",\"aggregateId\":\"" + pl.getId()
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"prelistingId\":" + pl.getId()
        + ",\"listingNo\":\"" + escapeJson(pl.getListingNo())
        + "\",\"agreementId\":" + pl.getAgreementId()
        + ",\"resourceUnitId\":" + resourceUnitId
        + ",\"closeReason\":\"" + escapeJson(closeReason)
        + "\",\"winningBidId\":" + (winningBidId == null ? "null" : winningBidId)
        + "}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Prelisting",
        Long.toString(pl.getId()), aggregateVersion, PRELISTING_CLOSED_EVENT, "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
  }

  private long resolveResourceUnitId(AgreementMapper mapper, long tenantId, long agreementId) {
    Long id = mapper.findFirstAgreementResourceUnitId(tenantId, agreementId);
    return id == null ? 0L : id;
  }

  @FunctionalInterface
  private interface TxWork<T> {
    T apply(AgreementMapper mapper, Connection conn) throws SQLException;
  }

  private <T> T inLocalTransaction(TxWork<T> work) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      Connection conn = session.getConnection();
      boolean manageAutoCommit = false;
      try {
        if (conn.getAutoCommit()) {
          conn.setAutoCommit(false);
          manageAutoCommit = true;
        }
        T result = work.apply(mapper, conn);
        if (manageAutoCommit) {
          conn.commit();
        } else {
          session.commit();
        }
        return result;
      } catch (SQLException | RuntimeException ex) {
        try {
          if (manageAutoCommit) conn.rollback(); else session.rollback();
        } catch (SQLException ignored) {
          // Preserve original exception
        }
        throw ex;
      } finally {
        if (manageAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
            // Reset by pool
          }
        }
      }
    }
  }

  private static HandoverOrderView mapHandover(HandoverOrderRowEntity r) {
    return new HandoverOrderView(
        r.getId(), r.getHandoverNo(), r.getAgreementId(), r.getHandoverType(),
        toInstant(r.getPlannedAt()), toInstant(r.getCompletedAt()), r.getStatus(), r.getSignedFileId());
  }

  private static HandoverItemView mapHandoverItem(HandoverItemRowEntity r) {
    return new HandoverItemView(
        r.getId(), r.getHandoverOrderId(), r.getItemType(), r.getItemName(),
        r.getBeforeValue(), r.getAfterValue(), r.getAmount(), r.getEvidenceFileId());
  }

  private static RenewalPriorityView mapRenewalPriority(RenewalPriorityRowEntity r) {
    return new RenewalPriorityView(
        r.getId(), r.getAgreementId(), r.getCustomerId(), r.getResourceUnitId(),
        toInstant(r.getPriorityStart()), toInstant(r.getPriorityEnd()), r.getPriorityMode(),
        r.getStatus(), toInstant(r.getDecisionAt()), r.getDecisionBy(), r.getDecisionReason());
  }

  private static PrelistingView mapPrelisting(PrelistingRecordRowEntity r) {
    return new PrelistingView(
        r.getId(), r.getAgreementId(), r.getRenewalPriorityId(), r.getResourceUnitId(),
        r.getListingNo(), r.getAskingMonthlyRent(), r.getCurrency(),
        r.getAvailableFromDate(), r.getEarliestPrelistDate(),
        Boolean.TRUE.equals(r.getIncumbentCanBid()), r.getStatus(), r.getWinningBidId(),
        r.getPublishedBy(), toInstant(r.getPublishedAt()), r.getRemark(),
        r.getVersion() == null ? 0 : r.getVersion());
  }

  private static BiddingEntryView mapBid(RenewalBiddingEntryRowEntity r) {
    return new BiddingEntryView(
        r.getId(), r.getPrelistingId(), r.getAgreementId(), r.getBidderType(),
        r.getBidderCustomerId(), r.getBidderName(), r.getBidMonthlyRent(),
        r.getProposedTermMonths() == null ? 12 : r.getProposedTermMonths(),
        r.getCurrency(), r.getRemark(), r.getStatus(),
        r.getVersion() == null ? 0 : r.getVersion(), toInstant(r.getCreatedAt()));
  }

  private static String trimOrNull(String s) {
    if (s == null) return null;
    String t = s.trim();
    return t.isEmpty() ? null : t;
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

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }
}
