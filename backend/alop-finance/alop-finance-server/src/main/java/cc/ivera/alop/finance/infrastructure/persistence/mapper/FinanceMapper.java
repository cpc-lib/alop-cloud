package cc.ivera.alop.finance.infrastructure.persistence.mapper;

import cc.ivera.alop.finance.infrastructure.persistence.entity.CollectionRecordRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.InvoiceQuotaReservationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.InvoiceableAllocationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.PaymentAllocationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReceivableRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.ReconciliationBatchRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundReservationRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.RefundReservationTargetRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositTransactionRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.SecurityDepositTxRowEntity;
import cc.ivera.alop.finance.infrastructure.persistence.entity.UnidentifiedCollectionRowEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FinanceMapper {

  int insertEscrowBankInstruction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("instructionNo") String instructionNo,
      @Param("escrowAccountId") long escrowAccountId,
      @Param("direction") String direction,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  int confirmEscrowBankInstructionResult(
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId,
      @Param("expectedVersion") int expectedVersion,
      @Param("targetStatus") String targetStatus,
      @Param("bankRef") String bankRef,
      @Param("now") LocalDateTime now);

  BigDecimal calculateEscrowSettledBalance(
      @Param("tenantId") long tenantId,
      @Param("escrowAccountId") long escrowAccountId);

  int insertReceivable(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("receivableNo") String receivableNo,
      @Param("customerId") long customerId,
      @Param("agreementId") long agreementId,
      @Param("billId") long billId,
      @Param("chargeType") String chargeType,
      @Param("dueDate") LocalDate dueDate,
      @Param("amount") BigDecimal amount,
      @Param("now") LocalDateTime now);

  int insertCollectionRecord(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("collectionNo") String collectionNo,
      @Param("customerId") long customerId,
      @Param("collectionType") String collectionType,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("currency") String currency,
      @Param("amount") BigDecimal amount,
      @Param("collectionDate") LocalDateTime collectionDate,
      @Param("status") String status);

  int allocateCollectionRecord(
      @Param("tenantId") long tenantId,
      @Param("collectionId") long collectionId,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount);

  CollectionRecordRowEntity findCollectionForAllocation(
      @Param("tenantId") long tenantId,
      @Param("collectionId") long collectionId);

  ReceivableRowEntity findReceivableForAllocation(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId);

  int allocateReceivable(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("now") LocalDateTime now);

  int insertPaymentAllocation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("collectionId") long collectionId,
      @Param("receivableId") long receivableId,
      @Param("amount") BigDecimal amount,
      @Param("operatorId") long operatorId,
      @Param("allocatedAt") LocalDateTime allocatedAt);

  int insertAccountingEntry(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("entryNo") String entryNo,
      @Param("businessId") long businessId,
      @Param("postingType") String postingType,
      @Param("occurredAt") LocalDateTime occurredAt,
      @Param("postingDate") LocalDate postingDate,
      @Param("description") String description);

  int insertAccountingLine(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("entryId") long entryId,
      @Param("accountCode") String accountCode,
      @Param("direction") String direction,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency);

  BigDecimal findReceivableOutstanding(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId);

  List<ReceivableRowEntity> listReceivables(
      @Param("tenantId") long tenantId,
      @Param("customerId") Long customerId,
      @Param("agreementId") Long agreementId,
      @Param("status") String status);

  PaymentAllocationRowEntity findPaymentAllocation(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId);

  int markPaymentAllocationReversed(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId);

  int insertAllocationReversal(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("originalAllocationId") long originalAllocationId,
      @Param("reversalAmount") BigDecimal reversalAmount,
      @Param("reason") String reason,
      @Param("operatorId") long operatorId,
      @Param("reversedAt") LocalDateTime reversedAt);

  CollectionRecordRowEntity findCollectionForReversal(
      @Param("tenantId") long tenantId,
      @Param("collectionId") long collectionId);

  int reverseCollectionRecord(
      @Param("tenantId") long tenantId,
      @Param("collectionId") long collectionId,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount);

  Integer findReceivableVersion(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId);

  int reverseReceivable(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("now") LocalDateTime now);

  ReceivableRowEntity findReceivableForQuote(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId,
      @Param("customerId") long customerId);

  SecurityDepositRowEntity findDepositForQuote(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId);

  RefundReservationRowEntity findRefundReservationByRequestId(
      @Param("tenantId") long tenantId,
      @Param("refundRequestId") String refundRequestId);

  RefundReservationRowEntity findRefundReservationByNo(
      @Param("tenantId") long tenantId,
      @Param("reservationNo") String reservationNo);

  List<RefundReservationTargetRowEntity> listRefundReservationTargets(
      @Param("tenantId") long tenantId,
      @Param("refundReservationId") long refundReservationId);

  BigDecimal findPostedAllocationAmount(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId);

  BigDecimal sumActiveRefundReservedForAllocation(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId);

  int insertRefundAmountReservation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("reservationNo") String reservationNo,
      @Param("refundRequestId") String refundRequestId,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("originalPaymentTransactionId") long originalPaymentTransactionId,
      @Param("customerId") long customerId,
      @Param("currency") String currency,
      @Param("requestedAmount") BigDecimal requestedAmount,
      @Param("reservedAmount") BigDecimal reservedAmount,
      @Param("now") LocalDateTime now);

  int insertRefundReservationTarget(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("refundReservationId") long refundReservationId,
      @Param("targetType") String targetType,
      @Param("targetId") long targetId,
      @Param("reservedAmount") BigDecimal reservedAmount,
      @Param("now") LocalDateTime now);

  int confirmRefundReservation(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("confirmedAmount") BigDecimal confirmedAmount,
      @Param("now") LocalDateTime now);

  int releaseRefundReservation(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("now") LocalDateTime now);

  BigDecimal sumInvoiceQuotaReserved(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId);

  InvoiceQuotaReservationRowEntity findInvoiceQuotaReservationByAppId(
      @Param("tenantId") long tenantId,
      @Param("invoiceApplicationId") long invoiceApplicationId);

  int insertInvoiceQuotaReservation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId,
      @Param("invoiceApplicationId") long invoiceApplicationId,
      @Param("reservedAmount") BigDecimal reservedAmount,
      @Param("now") LocalDateTime now);

  int insertInvoiceQuotaReservationWithStatus(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId,
      @Param("invoiceApplicationId") long invoiceApplicationId,
      @Param("reservedAmount") BigDecimal reservedAmount,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  int reserveAllocationInvoiceQuota(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId,
      @Param("amount") BigDecimal amount);

  int releaseAllocationInvoiceQuota(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId,
      @Param("amount") BigDecimal amount);

  int reserveAllocationRefundAmount(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId,
      @Param("amount") BigDecimal amount);

  int releaseAllocationRefundAmount(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId,
      @Param("amount") BigDecimal amount);

  int updateInvoiceQuotaReservationStatus(
      @Param("tenantId") long tenantId,
      @Param("invoiceApplicationId") long invoiceApplicationId,
      @Param("expectedStatus") String expectedStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("targetStatus") String targetStatus,
      @Param("now") LocalDateTime now);

  ReconciliationBatchRowEntity findReconciliationBatch(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate);

  int insertReconciliationBatch(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchNo") String batchNo,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate,
      @Param("now") LocalDateTime now);

  List<ReceivableRowEntity> listOverdueReceivableCandidates(
      @Param("today") LocalDate today,
      @Param("limit") int limit);

  int markReceivableOverdue(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("today") LocalDate today,
      @Param("now") LocalDateTime now);

  SecurityDepositRowEntity findSecurityDepositByAgreement(
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId);

  SecurityDepositRowEntity findSecurityDepositById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  SecurityDepositTxRowEntity findSecurityDepositTransactionByIdempotencyKey(
      @Param("tenantId") long tenantId,
      @Param("depositAccountId") long depositAccountId,
      @Param("idempotencyKey") String idempotencyKey);

  List<SecurityDepositTransactionRowEntity> listSecurityDepositTransactions(
      @Param("tenantId") long tenantId,
      @Param("depositAccountId") long depositAccountId);

  ReceivableRowEntity findReceivableForDepositDeduction(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId);

  int deductReceivable(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("now") LocalDateTime now);

  int settleSecurityDeposit(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("deductionTotal") BigDecimal deductionTotal,
      @Param("refundAmt") BigDecimal refundAmt,
      @Param("newBalance") BigDecimal newBalance,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  int deductSecurityDeposit(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  int refundSecurityDeposit(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  int updateSecurityDepositStatus(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  int reserveDepositWithdrawFromAvailable(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("now") LocalDateTime now);

  int reserveDepositWithdrawFromRefunded(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("now") LocalDateTime now);

  int releaseDepositWithdrawReservation(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("amount") BigDecimal amount,
      @Param("restoreToAvailable") boolean restoreToAvailable,
      @Param("restoreStatus") String restoreStatus,
      @Param("now") LocalDateTime now);

  int applyDepositWithdrawSucceeded(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("creditRefunded") boolean creditRefunded,
      @Param("deductReserved") boolean deductReserved,
      @Param("deductAvailable") boolean deductAvailable,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  int applyDepositWithdrawFailed(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("restoreToAvailable") boolean restoreToAvailable,
      @Param("now") LocalDateTime now);

  int insertSecurityDepositAccount(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("agreementId") long agreementId,
      @Param("customerId") long customerId,
      @Param("currency") String currency,
      @Param("requiredAmount") BigDecimal requiredAmount,
      @Param("receivedAmount") BigDecimal receivedAmount,
      @Param("availableBalance") BigDecimal availableBalance,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  int transferOutSecurityDeposit(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  int creditSecurityDeposit(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("requiredAmount") BigDecimal requiredAmount,
      @Param("amount") BigDecimal amount,
      @Param("nextStatus") String nextStatus,
      @Param("now") LocalDateTime now);

  ReceivableRowEntity findReceivableByNo(
      @Param("tenantId") long tenantId,
      @Param("receivableNo") String receivableNo);

  int insertSecurityDepositTransaction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("depositAccountId") long depositAccountId,
      @Param("transactionType") String transactionType,
      @Param("sourceType") String sourceType,
      @Param("sourceId") Long sourceId,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("reason") String reason,
      @Param("idempotencyKey") String idempotencyKey,
      @Param("createdBy") long createdBy,
      @Param("now") LocalDateTime now);

  List<UnidentifiedCollectionRowEntity> listUnidentifiedCollections(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit,
      @Param("offset") int offset);

  UnidentifiedCollectionRowEntity findUnidentifiedCollection(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  int claimUnidentifiedCollection(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("customerId") long customerId,
      @Param("agreementId") Long agreementId,
      @Param("resultingCollectionId") long resultingCollectionId,
      @Param("operatorId") long operatorId,
      @Param("claimReason") String claimReason,
      @Param("now") LocalDateTime now);

  int refundUnidentifiedCollection(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("reason") String reason,
      @Param("now") LocalDateTime now);

  int reopenUnidentifiedCollection(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("reason") String reason,
      @Param("now") LocalDateTime now);

  long countOutboxByStatus(@Param("status") String status);

  long countOpenReceivables(@Param("tenantId") long tenantId);

  long countUnidentifiedCollections(@Param("tenantId") long tenantId);

  long countHeldSecurityDeposits(@Param("tenantId") long tenantId);

  long countReservedRefunds(@Param("tenantId") long tenantId);

  long countOpenReconciliationExceptions(@Param("tenantId") long tenantId);

  ReceivableRowEntity findReceivableDetailById(
      @Param("tenantId") long tenantId,
      @Param("receivableId") long receivableId);

  List<ReceivableRowEntity> listReceivableDetailsByCustomer(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  int updateReceivableState(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("newVersion") int newVersion,
      @Param("originalAmount") BigDecimal originalAmount,
      @Param("adjustmentAmount") BigDecimal adjustmentAmount,
      @Param("receivableAmount") BigDecimal receivableAmount,
      @Param("allocatedAmount") BigDecimal allocatedAmount,
      @Param("outstandingAmount") BigDecimal outstandingAmount,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  CollectionRecordRowEntity findCollectionDetailById(
      @Param("tenantId") long tenantId,
      @Param("collectionId") long collectionId);

  List<CollectionRecordRowEntity> listCollectionDetailsByCustomer(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  int updateCollectionState(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("newVersion") int newVersion,
      @Param("allocatedAmount") BigDecimal allocatedAmount,
      @Param("unallocatedAmount") BigDecimal unallocatedAmount,
      @Param("status") String status);

  RefundReservationRowEntity findRefundReservationDetailByNo(
      @Param("tenantId") long tenantId,
      @Param("reservationNo") String reservationNo);

  RefundReservationRowEntity findRefundReservationDetailByRequestId(
      @Param("tenantId") long tenantId,
      @Param("refundRequestId") String refundRequestId);

  int updateRefundReservationState(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("newVersion") int newVersion,
      @Param("confirmedAmount") BigDecimal confirmedAmount,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  int updateSecurityDepositState(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("newVersion") int newVersion,
      @Param("receivedAmount") BigDecimal receivedAmount,
      @Param("deductedAmount") BigDecimal deductedAmount,
      @Param("refundedAmount") BigDecimal refundedAmount,
      @Param("reservedRefundAmount") BigDecimal reservedRefundAmount,
      @Param("availableBalance") BigDecimal availableBalance,
      @Param("status") String status);

  UnidentifiedCollectionRowEntity findUnidentifiedCollectionDetail(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  int insertUnidentifiedCollection(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("payerNameRaw") String payerNameRaw,
      @Param("currency") String currency,
      @Param("amount") BigDecimal amount,
      @Param("receivedAt") LocalDateTime receivedAt,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  int updateUnidentifiedCollectionState(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("newVersion") int newVersion,
      @Param("status") String status,
      @Param("claimedCustomerId") Long claimedCustomerId,
      @Param("claimedAgreementId") Long claimedAgreementId,
      @Param("resultingCollectionId") Long resultingCollectionId,
      @Param("claimedBy") Long claimedBy,
      @Param("claimedAt") LocalDateTime claimedAt,
      @Param("claimReason") String claimReason,
      @Param("now") LocalDateTime now);

  ReconciliationBatchRowEntity findReconciliationBatchById(
      @Param("tenantId") long tenantId,
      @Param("batchId") long batchId);

  int updateReconciliationBatchState(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("totalChannelCount") long totalChannelCount,
      @Param("totalLocalCount") long totalLocalCount,
      @Param("matchedCount") long matchedCount,
      @Param("exceptionCount") long exceptionCount,
      @Param("status") String status,
      @Param("finishedAt") LocalDateTime finishedAt);

  int insertReconciliationBatchState(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("batchNo") String batchNo,
      @Param("channel") String channel,
      @Param("statementDate") LocalDate statementDate,
      @Param("status") String status,
      @Param("totalChannelCount") long totalChannelCount,
      @Param("totalLocalCount") long totalLocalCount,
      @Param("matchedCount") long matchedCount,
      @Param("exceptionCount") long exceptionCount,
      @Param("startedAt") LocalDateTime startedAt,
      @Param("finishedAt") LocalDateTime finishedAt);

  PaymentAllocationRowEntity findPaymentAllocationDetailById(
      @Param("tenantId") long tenantId,
      @Param("allocationId") long allocationId);

  List<InvoiceableAllocationRowEntity> listCustomerInvoiceableAllocations(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("limit") int limit);
}
