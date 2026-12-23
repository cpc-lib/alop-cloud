package com.company.alop.finance.infrastructure.persistence.repository;

import com.company.alop.finance.api.enums.AllocationStatus;
import com.company.alop.finance.domain.allocation.PaymentAllocation;
import com.company.alop.finance.domain.allocationreversal.AllocationReversal;
import com.company.alop.finance.domain.collection.CollectionRecord;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.reconciliation.ReconciliationBatch;
import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import com.company.alop.finance.domain.refundreservation.RefundReservationTarget;
import com.company.alop.finance.domain.repository.AllocationRepository;
import com.company.alop.finance.domain.repository.CollectionRepository;
import com.company.alop.finance.domain.repository.ReceivableRepository;
import com.company.alop.finance.domain.repository.ReconciliationRepository;
import com.company.alop.finance.domain.repository.RefundReservationRepository;
import com.company.alop.finance.domain.repository.SecurityDepositRepository;
import com.company.alop.finance.domain.repository.UnidentifiedCollectionRepository;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import com.company.alop.finance.infrastructure.persistence.converter.FinanceConverter;
import com.company.alop.finance.infrastructure.persistence.entity.CollectionRecordEntity;
import com.company.alop.finance.infrastructure.persistence.entity.ReceivableEntity;
import com.company.alop.finance.infrastructure.persistence.entity.ReconciliationBatchEntity;
import com.company.alop.finance.infrastructure.persistence.entity.RefundAmountReservationEntity;
import com.company.alop.finance.infrastructure.persistence.entity.SecurityDepositAccountEntity;
import com.company.alop.finance.infrastructure.persistence.entity.UnidentifiedCollectionEntity;
import com.company.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML persistence adapter for finance domain repositories. */
public class MybatisFinanceRepository
    implements ReceivableRepository, CollectionRepository, AllocationRepository,
    RefundReservationRepository, SecurityDepositRepository,
    UnidentifiedCollectionRepository, ReconciliationRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier ids;

  public MybatisFinanceRepository(DataSource dataSource, LongSupplier ids) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(FinanceMapper.class), List.of("mapper/FinanceMapper.xml")), ids);
  }

  public MybatisFinanceRepository(SqlSessionFactory sqlSessionFactory, LongSupplier ids) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.ids = Objects.requireNonNull(ids, "ids must not be null");
  }

  private <T> T read(Function<FinanceMapper, T> fn) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return fn.apply(session.getMapper(FinanceMapper.class));
    }
  }

  private <T> T write(Function<FinanceMapper, T> fn) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        T result = fn.apply(session.getMapper(FinanceMapper.class));
        session.commit();
        return result;
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  @Override
  public Optional<Receivable> findReceivable(long tenantId, long receivableId) {
    return read(m -> Optional.ofNullable(m.findReceivableDetailById(tenantId, receivableId))
        .map(row -> FinanceConverter.toDomain(receivableEntity(row))));
  }

  @Override
  public List<Receivable> findReceivablesByCustomer(long tenantId, long customerId) {
    return read(m -> {
      List<Receivable> list = new ArrayList<>();
      for (Map<String, Object> row : m.listReceivableDetailsByCustomer(tenantId, customerId)) {
        list.add(FinanceConverter.toDomain(receivableEntity(row)));
      }
      return list;
    });
  }

  @Override
  public void save(Receivable receivable) {
    write(m -> {
      Map<String, Object> existing = m.findReceivableDetailById(receivable.tenantId, receivable.id);
      if (existing == null) {
        return m.insertReceivable(receivable.id, receivable.tenantId, receivable.receivableNo,
            receivable.customerId, receivable.agreementId, receivable.billId, receivable.chargeType,
            receivable.dueDate, receivable.originalAmount, toLdt(receivable.createdAt));
      }
      int updated = m.updateReceivableState(receivable.tenantId, receivable.id,
          receivable.version, receivable.originalAmount, receivable.adjustmentAmount,
          receivable.receivableAmount, receivable.allocatedAmount, receivable.outstandingAmount,
          receivable.status.name(), toLdt(receivable.updatedAt));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<CollectionRecord> findCollection(long tenantId, long collectionId) {
    return read(m -> Optional.ofNullable(m.findCollectionDetailById(tenantId, collectionId))
        .map(row -> FinanceConverter.toDomain(collectionEntity(row))));
  }

  @Override
  public List<CollectionRecord> findCollectionsByCustomer(long tenantId, long customerId) {
    return read(m -> {
      List<CollectionRecord> list = new ArrayList<>();
      for (Map<String, Object> row : m.listCollectionDetailsByCustomer(tenantId, customerId)) {
        list.add(FinanceConverter.toDomain(collectionEntity(row)));
      }
      return list;
    });
  }

  @Override
  public void save(CollectionRecord collection) {
    write(m -> {
      Map<String, Object> existing = m.findCollectionDetailById(collection.tenantId, collection.id);
      if (existing == null) {
        return m.insertCollectionRecord(collection.id, collection.tenantId, collection.collectionNo,
            collection.customerId, collection.collectionType, collection.sourceType,
            collection.sourceId, collection.currency, collection.amount,
            toLdt(collection.collectionDate), collection.status.name());
      }
      int updated = m.updateCollectionState(collection.tenantId, collection.id,
          collection.version, collection.allocatedAmount, collection.unallocatedAmount,
          collection.status.name());
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<PaymentAllocation> findAllocation(long tenantId, long allocationId) {
    return read(m -> {
      Map<String, Object> row = m.findPaymentAllocationDetailById(tenantId, allocationId);
      if (row == null) {
        return Optional.empty();
      }
      PaymentAllocation a = new PaymentAllocation();
      a.id = toLong(col(row, "id"));
      a.tenantId = toLong(col(row, "tenant_id"));
      a.collectionId = toLong(col(row, "collection_id"));
      a.receivableId = toLong(col(row, "receivable_id"));
      a.allocationAmount = toDecimal(col(row, "allocation_amount"));
      a.allocationType = toStr(col(row, "allocation_type"));
      a.operatorId = toLongObj(col(row, "operator_id"));
      a.allocatedAt = toInstant(col(row, "allocated_at"));
      a.status = AllocationStatus.valueOf(toStr(col(row, "status")));
      return Optional.of(a);
    });
  }

  @Override
  public void insert(PaymentAllocation allocation) {
    write(m -> m.insertPaymentAllocation(allocation.id, allocation.tenantId, allocation.collectionId,
        allocation.receivableId, allocation.allocationAmount,
        allocation.operatorId == null ? 0L : allocation.operatorId, toLdt(allocation.allocatedAt)));
  }

  @Override
  public void reverse(PaymentAllocation allocation, AllocationReversal reversal) {
    write(m -> {
      if (m.markPaymentAllocationReversed(allocation.tenantId, allocation.id) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return m.insertAllocationReversal(reversal.id(), reversal.tenantId(),
          reversal.originalAllocationId(), reversal.reversalAmount(), reversal.reason(),
          reversal.operatorId(), toLdt(reversal.reversedAt()));
    });
  }

  @Override
  public Optional<RefundAmountReservation> findByNo(long tenantId, String reservationNo) {
    return read(m -> {
      Map<String, Object> row = m.findRefundReservationDetailByNo(tenantId, reservationNo);
      return row == null ? Optional.empty() : Optional.of(refundReservation(m, row));
    });
  }

  @Override
  public Optional<RefundAmountReservation> findByRequestId(long tenantId, String refundRequestId) {
    return read(m -> {
      Map<String, Object> row = m.findRefundReservationDetailByRequestId(tenantId, refundRequestId);
      return row == null ? Optional.empty() : Optional.of(refundReservation(m, row));
    });
  }

  @Override
  public void save(RefundAmountReservation reservation) {
    write(m -> {
      Map<String, Object> existing = m.findRefundReservationDetailByNo(
          reservation.tenantId, reservation.reservationNo);
      LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
      if (existing == null) {
        m.insertRefundAmountReservation(reservation.id, reservation.tenantId, reservation.reservationNo,
            reservation.refundRequestId, reservation.paymentOrderId, reservation.originalPaymentTransactionId,
            reservation.customerId, reservation.currency, reservation.requestedAmount,
            reservation.reservedAmount, now);
        for (RefundReservationTarget target : reservation.targets) {
          m.insertRefundReservationTarget(ids.getAsLong(), reservation.tenantId, reservation.id,
              target.targetType(), target.targetId(), target.reservedAmount(), now);
        }
        return 1;
      }
      int updated = m.updateRefundReservationState(reservation.tenantId, reservation.id,
          reservation.version, reservation.confirmedAmount, reservation.status.name(), now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<SecurityDepositAccount> findDeposit(long tenantId, long accountId) {
    return read(m -> Optional.ofNullable(m.findSecurityDepositById(tenantId, accountId))
        .map(row -> FinanceConverter.toDomain(depositEntity(row))));
  }

  @Override
  public Optional<SecurityDepositAccount> findDepositByAgreement(long tenantId, long agreementId) {
    return read(m -> Optional.ofNullable(m.findSecurityDepositByAgreement(tenantId, agreementId))
        .map(row -> FinanceConverter.toDomain(depositEntity(row))));
  }

  @Override
  public void save(SecurityDepositAccount account) {
    write(m -> {
      int updated = m.updateSecurityDepositState(account.tenantId, account.id, account.version,
          account.receivedAmount, account.deductedAmount, account.refundedAmount,
          account.reservedRefundAmount, account.availableBalance, account.status.name());
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<UnidentifiedCollection> findUnidentified(long tenantId, long id) {
    return read(m -> Optional.ofNullable(m.findUnidentifiedCollectionDetail(tenantId, id))
        .map(row -> FinanceConverter.toDomain(unidentifiedEntity(row))));
  }

  @Override
  public void save(UnidentifiedCollection collection) {
    write(m -> {
      Map<String, Object> existing = m.findUnidentifiedCollectionDetail(collection.tenantId, collection.id);
      LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
      if (existing == null) {
        return m.insertUnidentifiedCollection(collection.id, collection.tenantId,
            collection.sourceType, collection.sourceId, collection.payerNameRaw,
            collection.currency, collection.amount, toLdt(collection.receivedAt),
            collection.status.name(), now);
      }
      int updated = m.updateUnidentifiedCollectionState(collection.tenantId, collection.id,
          collection.version, collection.status.name(), collection.claimedCustomerId,
          collection.claimedAgreementId, collection.resultingCollectionId, collection.claimedBy,
          toLdt(collection.claimedAt), collection.claimReason, now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<ReconciliationBatch> findBatch(long tenantId, long batchId) {
    return read(m -> Optional.ofNullable(m.findReconciliationBatchById(tenantId, batchId))
        .map(row -> FinanceConverter.toDomain(reconciliationEntity(row))));
  }

  @Override
  public void save(ReconciliationBatch batch) {
    write(m -> {
      Map<String, Object> existing = m.findReconciliationBatchById(batch.tenantId, batch.id);
      if (existing == null) {
        return m.insertReconciliationBatchState(batch.id, batch.tenantId, batch.batchNo, batch.channel,
            batch.statementDate, batch.status.name(), batch.totalChannelCount, batch.totalLocalCount,
            batch.matchedCount, batch.exceptionCount, toLdt(batch.startedAt), toLdt(batch.finishedAt));
      }
      int updated = m.updateReconciliationBatchState(batch.tenantId, batch.id, batch.totalChannelCount,
          batch.totalLocalCount, batch.matchedCount, batch.exceptionCount, batch.status.name(),
          toLdt(batch.finishedAt));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  private static RefundAmountReservation refundReservation(FinanceMapper mapper, Map<String, Object> row) {
    RefundAmountReservationEntity e = new RefundAmountReservationEntity();
    e.id = toLong(col(row, "id"));
    e.tenantId = toLong(col(row, "tenant_id"));
    e.reservationNo = toStr(col(row, "reservation_no"));
    e.refundRequestId = toStr(col(row, "refund_request_id"));
    e.paymentOrderId = toLong(col(row, "payment_order_id"));
    e.originalPaymentTransactionId = toLong(col(row, "original_payment_transaction_id"));
    e.customerId = toLong(col(row, "customer_id"));
    e.currency = toStr(col(row, "currency"));
    e.requestedAmount = toDecimal(col(row, "requested_amount"));
    e.reservedAmount = toDecimal(col(row, "reserved_amount"));
    e.confirmedAmount = toDecimal(col(row, "confirmed_amount"));
    e.status = toStr(col(row, "status"));
    e.expireAt = toInstant(col(row, "expire_at"));
    e.version = toInt(col(row, "version"));
    List<RefundReservationTarget> targets = new ArrayList<>();
    for (Map<String, Object> t : mapper.listRefundReservationTargets(e.tenantId, e.id)) {
      targets.add(new RefundReservationTarget(
          toStr(col(t, "target_type")), toLong(col(t, "target_id")),
          toDecimal(col(t, "reserved_amount"))));
    }
    return FinanceConverter.toDomain(e, targets);
  }

  private static ReceivableEntity receivableEntity(Map<String, Object> r) {
    ReceivableEntity e = new ReceivableEntity();
    e.id = toLong(col(r, "id")); e.tenantId = toLong(col(r, "tenant_id"));
    e.receivableNo = toStr(col(r, "receivable_no")); e.customerId = toLong(col(r, "customer_id"));
    e.agreementId = toLong(col(r, "agreement_id")); e.billId = toLong(col(r, "bill_id"));
    e.chargeType = toStr(col(r, "charge_type")); e.dueDate = toLocalDate(col(r, "due_date"));
    e.originalAmount = toDecimal(col(r, "original_amount"));
    e.adjustmentAmount = toDecimal(col(r, "adjustment_amount"));
    e.receivableAmount = toDecimal(col(r, "receivable_amount"));
    e.allocatedAmount = toDecimal(col(r, "allocated_amount"));
    e.outstandingAmount = toDecimal(col(r, "outstanding_amount"));
    e.status = toStr(col(r, "status")); e.version = toInt(col(r, "version"));
    e.createdAt = toInstant(col(r, "created_at")); e.updatedAt = toInstant(col(r, "updated_at"));
    return e;
  }

  private static CollectionRecordEntity collectionEntity(Map<String, Object> r) {
    CollectionRecordEntity e = new CollectionRecordEntity();
    e.id = toLong(col(r, "id")); e.tenantId = toLong(col(r, "tenant_id"));
    e.collectionNo = toStr(col(r, "collection_no")); e.customerId = toLong(col(r, "customer_id"));
    e.collectionType = toStr(col(r, "collection_type")); e.sourceType = toStr(col(r, "source_type"));
    e.sourceId = toLong(col(r, "source_id")); e.currency = toStr(col(r, "currency"));
    e.amount = toDecimal(col(r, "amount")); e.allocatedAmount = toDecimal(col(r, "allocated_amount"));
    e.unallocatedAmount = toDecimal(col(r, "unallocated_amount"));
    e.collectionDate = toInstant(col(r, "collection_date")); e.status = toStr(col(r, "status"));
    e.version = toInt(col(r, "version"));
    return e;
  }

  private static SecurityDepositAccountEntity depositEntity(Map<String, Object> r) {
    SecurityDepositAccountEntity e = new SecurityDepositAccountEntity();
    e.id = toLong(col(r, "id")); e.tenantId = toLong(col(r, "tenant_id"));
    e.agreementId = toLong(col(r, "agreement_id")); e.customerId = toLong(col(r, "customer_id"));
    e.currency = toStr(col(r, "currency")); e.requiredAmount = toDecimal(col(r, "required_amount"));
    e.receivedAmount = toDecimal(col(r, "received_amount"));
    e.deductedAmount = toDecimal(col(r, "deducted_amount"));
    e.refundedAmount = toDecimal(col(r, "refunded_amount"));
    Object reserved = col(r, "reserved_refund_amount");
    e.reservedRefundAmount = reserved == null ? BigDecimal.ZERO : toDecimal(reserved);
    e.availableBalance = toDecimal(col(r, "available_balance"));
    e.status = toStr(col(r, "status")); e.version = toInt(col(r, "version"));
    return e;
  }

  private static UnidentifiedCollectionEntity unidentifiedEntity(Map<String, Object> r) {
    UnidentifiedCollectionEntity e = new UnidentifiedCollectionEntity();
    e.id = toLong(col(r, "id")); e.tenantId = toLong(col(r, "tenant_id"));
    e.sourceType = toStr(col(r, "source_type")); e.sourceId = toLong(col(r, "source_id"));
    e.payerNameRaw = toStr(col(r, "payer_name_raw")); e.currency = toStr(col(r, "currency"));
    e.amount = toDecimal(col(r, "amount")); e.receivedAt = toInstant(col(r, "received_at"));
    e.status = toStr(col(r, "status"));
    e.claimedCustomerId = toLongObj(col(r, "claimed_customer_id"));
    e.claimedAgreementId = toLongObj(col(r, "claimed_agreement_id"));
    e.resultingCollectionId = toLongObj(col(r, "resulting_collection_id"));
    e.claimedBy = toLongObj(col(r, "claimed_by"));
    e.claimedAt = toInstant(col(r, "claimed_at"));
    e.claimReason = toStr(col(r, "claim_reason"));
    e.version = toInt(col(r, "version"));
    return e;
  }

  private static ReconciliationBatchEntity reconciliationEntity(Map<String, Object> r) {
    ReconciliationBatchEntity e = new ReconciliationBatchEntity();
    e.id = toLong(col(r, "id")); e.tenantId = toLong(col(r, "tenant_id"));
    e.batchNo = toStr(col(r, "batch_no")); e.channel = toStr(col(r, "channel"));
    e.statementDate = toLocalDate(col(r, "statement_date")); e.status = toStr(col(r, "status"));
    e.totalChannelCount = toLong(col(r, "total_channel_count"));
    e.totalLocalCount = toLong(col(r, "total_local_count"));
    e.matchedCount = toLong(col(r, "matched_count"));
    e.exceptionCount = toLong(col(r, "exception_count"));
    e.startedAt = toInstant(col(r, "started_at")); e.finishedAt = toInstant(col(r, "finished_at"));
    return e;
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

  private static Long toLongObj(Object val) {
    if (val == null) return null;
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
    if (val instanceof java.sql.Date d) return d.toLocalDate();
    if (val instanceof Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC).toLocalDate();
    return LocalDate.parse(String.valueOf(val));
  }

  private static LocalDateTime toLdt(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
