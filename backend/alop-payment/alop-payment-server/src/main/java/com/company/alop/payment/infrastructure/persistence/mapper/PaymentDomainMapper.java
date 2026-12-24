package com.company.alop.payment.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * XML-backed mapper for full payment domain persistence (V1 + V2 hardening schema).
 * All tenant-owned queries and updates filter by {@code tenant_id} and use optimistic CAS.
 * Never uses {@code SELECT ... FOR UPDATE} or {@code LOCK IN SHARE MODE}.
 */
@Mapper
public interface PaymentDomainMapper {

  // --- PaymentOrder ---

  int insertPaymentOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentNo") String paymentNo,
      @Param("customerId") long customerId,
      @Param("paymentScene") String paymentScene,
      @Param("channel") String channel,
      @Param("currency") String currency,
      @Param("amount") BigDecimal amount,
      @Param("status") String status,
      @Param("expireAt") LocalDateTime expireAt,
      @Param("idempotencyKey") String idempotencyKey,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findPaymentOrderByTenantAndNo(
      @Param("tenantId") long tenantId,
      @Param("paymentNo") String paymentNo);

  Map<String, Object> findPaymentOrderByNo(@Param("paymentNo") String paymentNo);

  Map<String, Object> findPaymentOrderById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<Map<String, Object>> listUnknownPaymentOrders(@Param("limit") int limit);

  int updatePaymentOrderStatusWithVersion(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("status") String status,
      @Param("paidTransactionId") Long paidTransactionId,
      @Param("paidAt") LocalDateTime paidAt,
      @Param("closedAt") LocalDateTime closedAt,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  // --- PaymentTransaction ---

  int insertPaymentTransaction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("attemptId") long attemptId,
      @Param("channel") String channel,
      @Param("providerMerchantId") String providerMerchantId,
      @Param("providerAppId") String providerAppId,
      @Param("channelTradeNo") String channelTradeNo,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("status") String status,
      @Param("occurredAt") LocalDateTime occurredAt,
      @Param("rawPayloadHash") String rawPayloadHash,
      @Param("lastStatusSource") String lastStatusSource);

  Map<String, Object> findPaymentTransactionByTrade(
      @Param("channel") String channel,
      @Param("channelTradeNo") String channelTradeNo);

  List<Map<String, Object>> listPaymentTransactionsByOrder(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  Long findLatestSucceededTransactionId(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  // --- RefundOrder & RefundTransaction ---

  int insertRefundOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("refundNo") String refundNo,
      @Param("paymentOrderId") long paymentOrderId,
      @Param("originalTransactionId") long originalTransactionId,
      @Param("refundAmount") BigDecimal refundAmount,
      @Param("reason") String reason,
      @Param("refundReservationId") String refundReservationId,
      @Param("status") String status,
      @Param("unknownSince") LocalDateTime unknownSince,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findRefundOrderByTenantAndNo(
      @Param("tenantId") long tenantId,
      @Param("refundNo") String refundNo);

  Map<String, Object> findRefundOrderByNo(@Param("refundNo") String refundNo);

  BigDecimal sumActiveRefundAmount(
      @Param("tenantId") long tenantId,
      @Param("paymentOrderId") long paymentOrderId);

  List<Map<String, Object>> listUnknownRefundOrders(@Param("limit") int limit);

  int markRefundOrderSucceeded(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("providerRefundNo") String providerRefundNo,
      @Param("expectedVersion") int expectedVersion,
      @Param("succeededAt") LocalDateTime succeededAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int markUnknownRefundOrderFailed(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("failedAt") LocalDateTime failedAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertRefundTransaction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("refundOrderId") long refundOrderId,
      @Param("channel") String channel,
      @Param("merchantConfigId") long merchantConfigId,
      @Param("providerRefundNo") String providerRefundNo,
      @Param("amount") BigDecimal amount,
      @Param("occurredAt") LocalDateTime occurredAt);

  // --- TenantPaymentMerchant ---

  List<Map<String, Object>> listMerchantsByTenant(@Param("tenantId") long tenantId);

  Map<String, Object> findMerchantByTenantAndId(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  Map<String, Object> findActiveMerchant(
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("now") LocalDateTime now);

  int insertMerchant(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("channel") String channel,
      @Param("merchantMode") String merchantMode,
      @Param("merchantId") String merchantId,
      @Param("appId") String appId,
      @Param("credentialRef") String credentialRef,
      @Param("certificateRef") String certificateRef,
      @Param("status") String status,
      @Param("priority") int priority,
      @Param("effectiveFrom") LocalDateTime effectiveFrom,
      @Param("effectiveTo") LocalDateTime effectiveTo,
      @Param("createdBy") long createdBy,
      @Param("createdAt") LocalDateTime createdAt,
      @Param("updatedAt") LocalDateTime updatedAt);
}
