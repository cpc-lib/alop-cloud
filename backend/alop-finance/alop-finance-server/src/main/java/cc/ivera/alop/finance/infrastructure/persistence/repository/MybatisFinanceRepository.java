package cc.ivera.alop.finance.infrastructure.persistence.repository;

import cc.ivera.alop.finance.api.enums.AllocationStatus;
import cc.ivera.alop.finance.domain.allocation.PaymentAllocation;
import cc.ivera.alop.finance.domain.allocationreversal.AllocationReversal;
import cc.ivera.alop.finance.domain.collection.CollectionRecord;
import cc.ivera.alop.finance.domain.receivable.Receivable;
import cc.ivera.alop.finance.domain.reconciliation.ReconciliationBatch;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.finance.domain.refundreservation.RefundReservationTarget;
import cc.ivera.alop.finance.domain.repository.AllocationRepository;
import cc.ivera.alop.finance.domain.repository.CollectionRepository;
import cc.ivera.alop.finance.domain.repository.ReceivableRepository;
import cc.ivera.alop.finance.domain.repository.ReconciliationRepository;
import cc.ivera.alop.finance.domain.repository.RefundReservationRepository;
import cc.ivera.alop.finance.domain.repository.SecurityDepositRepository;
import cc.ivera.alop.finance.domain.repository.UnidentifiedCollectionRepository;
import cc.ivera.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import cc.ivera.alop.finance.domain.unidentifiedcollection.UnidentifiedCollection;
import cc.ivera.alop.finance.infrastructure.persistence.converter.FinanceConverter;
import cc.ivera.alop.finance.infrastructure.persistence.entity.CollectionRecordEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.CollectionRecordRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.PaymentAllocationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReceivableEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReceivableRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationBatchEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationBatchRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundAmountReservationEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundReservationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundReservationTargetRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositAccountEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.UnidentifiedCollectionEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.UnidentifiedCollectionRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.FinanceMapper;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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
      for (ReceivableRowEntity row : m.listReceivableDetailsByCustomer(tenantId, customerId)) {
        list.add(FinanceConverter.toDomain(receivableEntity(row)));
      }
      return list;
    });
  }

  @Override
  public void save(Receivable receivable) {
    write(m -> {
      ReceivableRowEntity existing = m.findReceivableDetailById(receivable.tenantId, receivable.id);
      if (existing == null) {
        return m.insertReceivable(receivable.id, receivable.tenantId, receivable.receivableNo,
            receivable.customerId, receivable.agreementId, receivable.billId, receivable.chargeType,
            receivable.dueDate, receivable.originalAmount, toLdt(receivable.createdAt));
      }
      int updated = m.updateReceivableState(receivable.tenantId, receivable.id,
          receivable.persistedVersion, receivable.version, receivable.originalAmount,
          receivable.adjustmentAmount, receivable.receivableAmount, receivable.allocatedAmount,
          receivable.outstandingAmount, receivable.status.name(), toLdt(receivable.updatedAt));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      receivable.persistedVersion = receivable.version;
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
      for (CollectionRecordRowEntity row : m.listCollectionDetailsByCustomer(tenantId, customerId)) {
        list.add(FinanceConverter.toDomain(collectionEntity(row)));
      }
      return list;
    });
  }

  @Override
  public void save(CollectionRecord collection) {
    write(m -> {
      CollectionRecordRowEntity existing = m.findCollectionDetailById(collection.tenantId, collection.id);
      if (existing == null) {
        return m.insertCollectionRecord(collection.id, collection.tenantId, collection.collectionNo,
            collection.customerId, collection.collectionType, collection.sourceType,
            collection.sourceId, collection.currency, collection.amount,
            toLdt(collection.collectionDate), collection.status.name());
      }
      int updated = m.updateCollectionState(collection.tenantId, collection.id,
          collection.persistedVersion, collection.version, collection.allocatedAmount,
          collection.unallocatedAmount, collection.status.name());
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      collection.persistedVersion = collection.version;
      return updated;
    });
  }

  @Override
  public Optional<PaymentAllocation> findAllocation(long tenantId, long allocationId) {
    return read(m -> {
      PaymentAllocationRowEntity row = m.findPaymentAllocationDetailById(tenantId, allocationId);
      if (row == null) {
        return Optional.empty();
      }
      PaymentAllocation a = new PaymentAllocation();
      a.id = row.getId();
      a.tenantId = row.getTenantId();
      a.collectionId = row.getCollectionId();
      a.receivableId = row.getReceivableId();
      a.allocationAmount = row.getAllocationAmount();
      a.allocationType = row.getAllocationType();
      a.operatorId = row.getOperatorId();
      a.allocatedAt = toInstant(row.getAllocatedAt());
      a.status = AllocationStatus.valueOf(row.getStatus());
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
  public void saveAllocationAtomically(
      CollectionRecord collection, Receivable receivable, PaymentAllocation allocation,
      CollectionRepository collections, ReceivableRepository receivables) {
    write(m -> {
      if (m.updateCollectionState(collection.tenantId, collection.id,
          collection.persistedVersion, collection.version, collection.allocatedAmount,
          collection.unallocatedAmount, collection.status.name()) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if (m.updateReceivableState(receivable.tenantId, receivable.id,
          receivable.persistedVersion, receivable.version, receivable.originalAmount,
          receivable.adjustmentAmount, receivable.receivableAmount, receivable.allocatedAmount,
          receivable.outstandingAmount, receivable.status.name(), toLdt(receivable.updatedAt)) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      m.insertPaymentAllocation(allocation.id, allocation.tenantId, allocation.collectionId,
          allocation.receivableId, allocation.allocationAmount,
          allocation.operatorId == null ? 0L : allocation.operatorId, toLdt(allocation.allocatedAt));
      collection.persistedVersion = collection.version;
      receivable.persistedVersion = receivable.version;
      return 1;
    });
  }

  @Override
  public void reverseAllocationAtomically(
      PaymentAllocation allocation, AllocationReversal reversal,
      CollectionRecord collection, Receivable receivable,
      CollectionRepository collections, ReceivableRepository receivables) {
    write(m -> {
      // CAS-mark allocation REVERSED first so concurrent reversals cannot double-credit collection/receivable.
      if (m.markPaymentAllocationReversed(allocation.tenantId, allocation.id) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      m.insertAllocationReversal(reversal.id(), reversal.tenantId(),
          reversal.originalAllocationId(), reversal.reversalAmount(), reversal.reason(),
          reversal.operatorId(), toLdt(reversal.reversedAt()));
      if (m.updateCollectionState(collection.tenantId, collection.id,
          collection.persistedVersion, collection.version, collection.allocatedAmount,
          collection.unallocatedAmount, collection.status.name()) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      if (m.updateReceivableState(receivable.tenantId, receivable.id,
          receivable.persistedVersion, receivable.version, receivable.originalAmount,
          receivable.adjustmentAmount, receivable.receivableAmount, receivable.allocatedAmount,
          receivable.outstandingAmount, receivable.status.name(), toLdt(receivable.updatedAt)) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      collection.persistedVersion = collection.version;
      receivable.persistedVersion = receivable.version;
      return 1;
    });
  }

  @Override
  public Optional<RefundAmountReservation> findByNo(long tenantId, String reservationNo) {
    return read(m -> {
      RefundReservationRowEntity row = m.findRefundReservationDetailByNo(tenantId, reservationNo);
      return row == null ? Optional.empty() : Optional.of(refundReservation(m, row));
    });
  }

  @Override
  public Optional<RefundAmountReservation> findByRequestId(long tenantId, String refundRequestId) {
    return read(m -> {
      RefundReservationRowEntity row = m.findRefundReservationDetailByRequestId(tenantId, refundRequestId);
      return row == null ? Optional.empty() : Optional.of(refundReservation(m, row));
    });
  }

  @Override
  public void save(RefundAmountReservation reservation) {
    write(m -> {
      RefundReservationRowEntity existing = m.findRefundReservationDetailByNo(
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
          reservation.persistedVersion, reservation.version, reservation.confirmedAmount,
          reservation.status.name(), now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      reservation.persistedVersion = reservation.version;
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
      int updated = m.updateSecurityDepositState(account.tenantId, account.id,
          account.persistedVersion, account.version, account.receivedAmount, account.deductedAmount,
          account.refundedAmount, account.reservedRefundAmount, account.availableBalance,
          account.status.name());
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      account.persistedVersion = account.version;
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
      UnidentifiedCollectionRowEntity existing = m.findUnidentifiedCollectionDetail(collection.tenantId, collection.id);
      LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
      if (existing == null) {
        return m.insertUnidentifiedCollection(collection.id, collection.tenantId,
            collection.sourceType, collection.sourceId, collection.payerNameRaw,
            collection.currency, collection.amount, toLdt(collection.receivedAt),
            collection.status.name(), now);
      }
      int updated = m.updateUnidentifiedCollectionState(collection.tenantId, collection.id,
          collection.persistedVersion, collection.version, collection.status.name(),
          collection.claimedCustomerId, collection.claimedAgreementId, collection.resultingCollectionId,
          collection.claimedBy, toLdt(collection.claimedAt), collection.claimReason, now);
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      collection.persistedVersion = collection.version;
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
      ReconciliationBatchRowEntity existing = m.findReconciliationBatchById(batch.tenantId, batch.id);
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

  private static RefundAmountReservation refundReservation(FinanceMapper mapper, RefundReservationRowEntity row) {
    RefundAmountReservationEntity e = new RefundAmountReservationEntity();
    e.id = row.getId();
    e.tenantId = row.getTenantId();
    e.reservationNo = row.getReservationNo();
    e.refundRequestId = row.getRefundRequestId();
    e.paymentOrderId = row.getPaymentOrderId();
    e.originalPaymentTransactionId = row.getOriginalPaymentTransactionId();
    e.customerId = row.getCustomerId();
    e.currency = row.getCurrency();
    e.requestedAmount = row.getRequestedAmount();
    e.reservedAmount = row.getReservedAmount();
    e.confirmedAmount = row.getConfirmedAmount();
    e.status = row.getStatus();
    e.expireAt = toInstant(row.getExpireAt());
    e.version = row.getVersion() == null ? 0 : row.getVersion();
    List<RefundReservationTarget> targets = new ArrayList<>();
    for (RefundReservationTargetRowEntity t : mapper.listRefundReservationTargets(e.tenantId, e.id)) {
      targets.add(new RefundReservationTarget(t.getTargetType(), t.getTargetId(), t.getReservedAmount()));
    }
    return FinanceConverter.toDomain(e, targets);
  }

  private static ReceivableEntity receivableEntity(ReceivableRowEntity r) {
    ReceivableEntity e = new ReceivableEntity();
    e.id = r.getId(); e.tenantId = r.getTenantId();
    e.receivableNo = r.getReceivableNo(); e.customerId = r.getCustomerId();
    e.agreementId = r.getAgreementId(); e.billId = r.getBillId();
    e.chargeType = r.getChargeType(); e.dueDate = r.getDueDate();
    e.originalAmount = r.getOriginalAmount();
    e.adjustmentAmount = r.getAdjustmentAmount();
    e.receivableAmount = r.getReceivableAmount();
    e.allocatedAmount = r.getAllocatedAmount();
    e.outstandingAmount = r.getOutstandingAmount();
    e.status = r.getStatus(); e.version = r.getVersion() == null ? 0 : r.getVersion();
    e.createdAt = toInstant(r.getCreatedAt()); e.updatedAt = toInstant(r.getUpdatedAt());
    return e;
  }

  private static CollectionRecordEntity collectionEntity(CollectionRecordRowEntity r) {
    CollectionRecordEntity e = new CollectionRecordEntity();
    e.id = r.getId(); e.tenantId = r.getTenantId();
    e.collectionNo = r.getCollectionNo(); e.customerId = r.getCustomerId();
    e.collectionType = r.getCollectionType(); e.sourceType = r.getSourceType();
    e.sourceId = r.getSourceId(); e.currency = r.getCurrency();
    e.amount = r.getAmount(); e.allocatedAmount = r.getAllocatedAmount();
    e.unallocatedAmount = r.getUnallocatedAmount();
    e.collectionDate = toInstant(r.getCollectionDate()); e.status = r.getStatus();
    e.version = r.getVersion() == null ? 0 : r.getVersion();
    return e;
  }

  private static SecurityDepositAccountEntity depositEntity(SecurityDepositRowEntity r) {
    SecurityDepositAccountEntity e = new SecurityDepositAccountEntity();
    e.id = r.getId(); e.tenantId = r.getTenantId();
    e.agreementId = r.getAgreementId(); e.customerId = r.getCustomerId();
    e.currency = r.getCurrency(); e.requiredAmount = r.getRequiredAmount();
    e.receivedAmount = r.getReceivedAmount();
    e.deductedAmount = r.getDeductedAmount();
    e.refundedAmount = r.getRefundedAmount();
    e.reservedRefundAmount = r.getReservedRefundAmount() == null ? BigDecimal.ZERO : r.getReservedRefundAmount();
    e.availableBalance = r.getAvailableBalance();
    e.status = r.getStatus(); e.version = r.getVersion() == null ? 0 : r.getVersion();
    return e;
  }

  private static UnidentifiedCollectionEntity unidentifiedEntity(UnidentifiedCollectionRowEntity r) {
    UnidentifiedCollectionEntity e = new UnidentifiedCollectionEntity();
    e.id = r.getId(); e.tenantId = r.getTenantId();
    e.sourceType = r.getSourceType(); e.sourceId = r.getSourceId();
    e.payerNameRaw = r.getPayerNameRaw(); e.currency = r.getCurrency();
    e.amount = r.getAmount(); e.receivedAt = toInstant(r.getReceivedAt());
    e.status = r.getStatus();
    e.claimedCustomerId = r.getClaimedCustomerId();
    e.claimedAgreementId = r.getClaimedAgreementId();
    e.resultingCollectionId = r.getResultingCollectionId();
    e.claimedBy = r.getClaimedBy();
    e.claimedAt = toInstant(r.getClaimedAt());
    e.claimReason = r.getClaimReason();
    e.version = r.getVersion() == null ? 0 : r.getVersion();
    return e;
  }

  private static ReconciliationBatchEntity reconciliationEntity(ReconciliationBatchRowEntity r) {
    ReconciliationBatchEntity e = new ReconciliationBatchEntity();
    e.id = r.getId(); e.tenantId = r.getTenantId();
    e.batchNo = r.getBatchNo(); e.channel = r.getChannel();
    e.statementDate = r.getStatementDate(); e.status = r.getStatus();
    e.totalChannelCount = r.getTotalChannelCount() == null ? 0L : r.getTotalChannelCount();
    e.totalLocalCount = r.getTotalLocalCount() == null ? 0L : r.getTotalLocalCount();
    e.matchedCount = r.getMatchedCount() == null ? 0L : r.getMatchedCount();
    e.exceptionCount = r.getExceptionCount() == null ? 0L : r.getExceptionCount();
    e.startedAt = toInstant(r.getStartedAt()); e.finishedAt = toInstant(r.getFinishedAt());
    return e;
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }

  private static LocalDateTime toLdt(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
