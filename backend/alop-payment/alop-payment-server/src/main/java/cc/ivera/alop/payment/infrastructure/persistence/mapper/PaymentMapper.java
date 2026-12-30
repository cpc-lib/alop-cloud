package cc.ivera.alop.payment.infrastructure.persistence.mapper;

import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentAttemptRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentBusinessRelationRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentOrderRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.PaymentTransactionRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.RefundOrderRowEntity;
import cc.ivera.alop.payment.infrastructure.persistence.entity.TenantPaymentMerchantRowEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PaymentMapper {

  int insertPaymentOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentNo") String paymentNo,
      @Param("customerId") long customerId,
      @Param("channel") String channel,
      @Param("currency") String currency,
      @Param("amount") BigDecimal amount,
      @Param("status") String status,
      @Param("expireAt") LocalDateTime expireAt,
      @Param("idempotencyKey") String idempotencyKey,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertPaymentOrderSimple(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentNo") String paymentNo,
      @Param("customerId") long customerId,
      @Param("channel") String channel,
      @Param("currency") String currency,
      @Param("amount") BigDecimal amount,
      @Param("status") String status,
      @Param("idempotencyKey") String idempotencyKey,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  PaymentOrderRowEntity findPaymentOrderSimpleByTenantAndNo(
      @Param("tenantId") long tenantId,
      @Param("paymentNo") String paymentNo);

  PaymentOrderRowEntity findPaymentOrderByTenantAndNo(
      @Param("tenantId") long tenantId,
      @Param("paymentNo") String paymentNo);

  PaymentOrderRowEntity findPaymentOrderByNo(@Param("paymentNo") String paymentNo);

  String findPaymentNoByIdempotencyKey(
      @Param("tenantId") long tenantId,
      @Param("idempotencyKey") String idempotencyKey);

  Long findTenantIdByOrderId(@Param("orderId") long orderId);

  int insertBusinessRelation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("expectedAmount") BigDecimal expectedAmount);

  List<PaymentBusinessRelationRowEntity> listBusinessRelations(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  int insertPaymentAttempt(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("attemptNo") String attemptNo,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("channel") String channel,
      @Param("paymentMethod") String paymentMethod,
      @Param("merchantConfigId") long merchantConfigId,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("expireAt") LocalDateTime expireAt,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  PaymentAttemptRowEntity findLatestPaymentAttempt(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  List<PaymentOrderRowEntity> listUnknownPayments(@Param("limit") int limit);

  int closeUnknownPayment(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int closePaymentOrder(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int markPaymentOrderSucceeded(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int markPaymentOrderLateSucceeded(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int markPaymentOrderSucceededSimple(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int bumpPaymentOrderForAttemptCas(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int bumpPaymentOrderForRefundCas(
      @Param("tenantId") long tenantId,
      @Param("orderId") long orderId,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertPaymentTransaction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("channel") String channel,
      @Param("providerMerchantId") String providerMerchantId,
      @Param("channelTradeNo") String channelTradeNo,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("occurredAt") LocalDateTime occurredAt,
      @Param("rawPayloadHash") String rawPayloadHash);

  PaymentTransactionRowEntity findPaymentTransactionByTrade(
      @Param("channel") String channel,
      @Param("channelTradeNo") String channelTradeNo);

  List<PaymentTransactionRowEntity> listTransactions(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  Long findLatestSucceededTransactionId(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  BigDecimal sumActiveRefundAmount(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  int insertRefundOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("refundNo") String refundNo,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("originalTransactionId") long originalTransactionId,
      @Param("refundAmount") BigDecimal refundAmount,
      @Param("reason") String reason);

  RefundOrderRowEntity findRefundDetailByTenantAndNo(
      @Param("tenantId") long tenantId,
      @Param("refundNo") String refundNo);

  RefundOrderRowEntity findRefundByNo(@Param("refundNo") String refundNo);

  List<RefundOrderRowEntity> listUnknownRefunds(@Param("limit") int limit);

  int markUnknownRefundFailed(
      @Param("tenantId") long tenantId,
      @Param("refundId") long refundId,
      @Param("version") int version);

  int insertRefundTransaction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("refundOrderId") long refundOrderId,
      @Param("channel") String channel,
      @Param("merchantConfigId") long merchantConfigId,
      @Param("providerRefundNo") String providerRefundNo,
      @Param("amount") BigDecimal amount,
      @Param("occurredAt") LocalDateTime occurredAt);

  int markRefundOrderSucceeded(
      @Param("tenantId") long tenantId,
      @Param("refundId") long refundId,
      @Param("providerRefundNo") String providerRefundNo,
      @Param("version") int version);

  List<TenantPaymentMerchantRowEntity> listMerchants(@Param("tenantId") long tenantId);

  int insertMerchant(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("merchantMode") String merchantMode,
      @Param("merchantId") String merchantId,
      @Param("appId") String appId,
      @Param("credentialRef") String credentialRef,
      @Param("certificateRef") String certificateRef,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("createdBy") long createdBy,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int markMerchantAsEscrow(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("escrowAccountId") long escrowAccountId);

  TenantPaymentMerchantRowEntity findMerchantByTenantAndId(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  TenantPaymentMerchantRowEntity findActiveMerchant(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("now") LocalDateTime now);

  Long findActiveEscrowMerchantId(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("escrowAccountId") long escrowAccountId,
      @Param("now") LocalDateTime now);

  int insertMismatchTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("errorCode") String errorCode,
      @Param("errorMessage") String errorMessage,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertCallbackLog(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("paymentNo") String paymentNo,
      @Param("bodyHash") String bodyHash,
      @Param("signatureValid") int signatureValid,
      @Param("processResult") String processResult,
      @Param("receivedAt") LocalDateTime receivedAt);

  long countOutboxByStatus(@Param("status") String status);

  long countPaymentsByStatus(@Param("status") String status);

  long countRefundsByStatus(@Param("status") String status);

  long countInflightPayments(@Param("tenantId") long tenantId);

  long countInflightRefunds(@Param("tenantId") long tenantId);
}
