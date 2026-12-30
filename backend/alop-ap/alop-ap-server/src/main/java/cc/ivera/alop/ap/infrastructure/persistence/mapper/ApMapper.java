package cc.ivera.alop.ap.infrastructure.persistence.mapper;

import cc.ivera.alop.ap.infrastructure.persistence.entity.PayableRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestItemRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.PaymentRequestRowEntity;
import cc.ivera.alop.ap.infrastructure.persistence.entity.SupplierRowEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for AP suppliers, payables, payment requests, commission consumer, and readiness probe. */
public interface ApMapper {

  int insertPayable(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("payableNo") String payableNo,
      @Param("supplierId") long supplierId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("currency") String currency,
      @Param("amount") BigDecimal amount,
      @Param("dueDate") LocalDate dueDate,
      @Param("now") LocalDateTime now);

  Integer existsPayableBySource(
      @Param("tenantId") long tenantId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId);

  int recordPayoutCas(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId,
      @Param("expectedVersion") int expectedVersion,
      @Param("amount") BigDecimal amount,
      @Param("updatedAt") LocalDateTime updatedAt);

  int recordPayoutWithoutVersion(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId,
      @Param("amount") BigDecimal amount,
      @Param("updatedAt") LocalDateTime updatedAt);

  BigDecimal findOutstanding(@Param("tenantId") long tenantId, @Param("payableId") long payableId);

  List<SupplierRowEntity> listSuppliers(@Param("tenantId") long tenantId);

  int insertSupplier(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("supplierNo") String supplierNo,
      @Param("supplierName") String supplierName,
      @Param("supplierType") String supplierType,
      @Param("taxNo") String taxNo,
      @Param("bankName") String bankName,
      @Param("bankAccountToken") String bankAccountToken,
      @Param("now") LocalDateTime now);

  List<PayableRowEntity> listPayables(
      @Param("tenantId") long tenantId,
      @Param("supplierId") Long supplierId,
      @Param("status") String status);

  PayableRowEntity findPayableSupplierAndOutstanding(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId);

  Integer findPayableVersion(@Param("tenantId") long tenantId, @Param("payableId") long payableId);

  int bumpPayableVersionCas(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  BigDecimal sumActiveRequestedAmountForPayable(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId);

  int insertPaymentRequest(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("requestNo") String requestNo,
      @Param("supplierId") long supplierId,
      @Param("currency") String currency,
      @Param("requestedAmount") BigDecimal requestedAmount,
      @Param("now") LocalDateTime now);

  int insertPaymentRequestItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId,
      @Param("payableId") long payableId,
      @Param("amount") BigDecimal amount);

  PaymentRequestRowEntity findPaymentRequest(
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId);

  int executePaymentRequestCas(
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int claimPaymentRequestForWithdrawCas(
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int revertPaymentRequestFromProcessingCas(
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId,
      @Param("targetStatus") String targetStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  List<PaymentRequestItemRowEntity> listPaymentRequestItems(
      @Param("tenantId") long tenantId,
      @Param("paymentRequestId") long paymentRequestId);

  List<PaymentRequestRowEntity> listUnknownPaymentRequests(@Param("limit") int limit);

  int resolveUnknownPaymentRequestCas(
      @Param("tenantId") long tenantId,
      @Param("requestId") long requestId,
      @Param("targetStatus") String targetStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  PayableRowEntity findPayableById(
      @Param("tenantId") long tenantId,
      @Param("payableId") long payableId);

  List<PaymentRequestRowEntity> listPaymentRequests(
      @Param("tenantId") long tenantId,
      @Param("status") String status);

  Integer existsPayoutOrderByNo(
      @Param("tenantId") long tenantId,
      @Param("payoutNo") String payoutNo);

  int insertPayoutOrderReceipt(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("payoutNo") String payoutNo,
      @Param("requestId") long requestId,
      @Param("channel") String channel,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("now") LocalDateTime now);

  long countOpenPayables(@Param("tenantId") long tenantId);

  long countOpenPaymentRequests(@Param("tenantId") long tenantId);
}
