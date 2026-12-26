package cc.ivera.alop.ap.infrastructure.persistence.mapper;

import cc.ivera.alop.ap.infrastructure.persistence.entity.PayableRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestItemRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PayoutOrderRowEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper backing domain repositories for {@code payable},
 * {@code payment_request}, {@code payment_request_item}, and {@code payout_order}.
 * All queries and mutations are strictly tenant-isolated and use optimistic CAS versioning.
 */
public interface ApDomainMapper {

  // --- payable ---

  PayableRowEntity findPayableById(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId);

  PayableRowEntity findPayableBySource(
      @Param("tenantId") long tenantId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId);

  Integer findPayableVersion(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId);

  int insertPayable(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("payableNo") String payableNo,
      @Param("supplierId") long supplierId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("currency") String currency,
      @Param("originalAmount") BigDecimal originalAmount,
      @Param("adjustmentAmount") BigDecimal adjustmentAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("paidAmount") BigDecimal paidAmount,
      @Param("outstandingAmount") BigDecimal outstandingAmount,
      @Param("dueDate") LocalDate dueDate,
      @Param("status") String status,
      @Param("version") int version,
      @Param("now") LocalDateTime now);

  int updatePayableCas(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId,
      @Param("expectedVersion") int expectedVersion,
      @Param("adjustmentAmount") BigDecimal adjustmentAmount,
      @Param("payableAmount") BigDecimal payableAmount,
      @Param("paidAmount") BigDecimal paidAmount,
      @Param("outstandingAmount") BigDecimal outstandingAmount,
      @Param("status") String status,
      @Param("updatedAt") LocalDateTime updatedAt);

  // --- payment_request & payment_request_item ---

  PaymentRequestRowEntity findPaymentRequestById(
      @Param("tenantId") long tenantId,
      @Param("requestId") long requestId);

  List<PaymentRequestItemRowEntity> findPaymentRequestItems(
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId);

  Integer findPaymentRequestVersion(
      @Param("tenantId") long tenantId,
      @Param("requestId") long requestId);

  long countActiveRequestsForPayable(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId);

  int insertPaymentRequest(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("requestNo") String requestNo,
      @Param("supplierId") long supplierId,
      @Param("currency") String currency,
      @Param("requestedAmount") BigDecimal requestedAmount,
      @Param("status") String status,
      @Param("workflowInstanceId") String workflowInstanceId,
      @Param("version") int version,
      @Param("now") LocalDateTime now);

  int insertPaymentRequestItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId,
      @Param("payableId") long payableId,
      @Param("amount") BigDecimal amount);

  int updatePaymentRequestCas(
      @Param("tenantId") long tenantId,
      @Param("requestId") long requestId,
      @Param("expectedVersion") int expectedVersion,
      @Param("status") String status,
      @Param("updatedAt") LocalDateTime updatedAt);

  // --- payout_order ---

  PayoutOrderRowEntity findPayoutOrderByRequestId(
      @Param("tenantId") long tenantId,
      @Param("requestId") long requestId);

  PayoutOrderRowEntity findPayoutOrderByProviderRequestNo(
      @Param("tenantId") long tenantId,
      @Param("providerRequestNo") String providerRequestNo);

  Integer findPayoutOrderVersion(
      @Param("tenantId") long tenantId,
      @Param("providerRequestNo") String providerRequestNo);

  int insertPayoutOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("payoutNo") String payoutNo,
      @Param("requestId") long requestId,
      @Param("channel") String channel,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("providerStatus") String providerStatus,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("status") String status,
      @Param("unknownSince") LocalDateTime unknownSince,
      @Param("lastQueryAt") LocalDateTime lastQueryAt,
      @Param("queryCount") int queryCount,
      @Param("version") int version,
      @Param("reservationHeld") boolean reservationHeld,
      @Param("lateSuccess") boolean lateSuccess,
      @Param("now") LocalDateTime now);

  int updatePayoutOrderCas(
      @Param("tenantId") long tenantId,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("expectedVersion") int expectedVersion,
      @Param("providerStatus") String providerStatus,
      @Param("status") String status,
      @Param("unknownSince") LocalDateTime unknownSince,
      @Param("lastQueryAt") LocalDateTime lastQueryAt,
      @Param("queryCount") int queryCount,
      @Param("reservationHeld") boolean reservationHeld,
      @Param("lateSuccess") boolean lateSuccess,
      @Param("updatedAt") LocalDateTime updatedAt);
}
