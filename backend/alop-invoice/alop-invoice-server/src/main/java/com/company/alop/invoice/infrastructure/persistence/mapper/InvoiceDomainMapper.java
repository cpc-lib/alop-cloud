package com.company.alop.invoice.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper backing all 5 invoice domain repositories:
 * {@code invoice}, {@code invoice_application}, {@code invoice_red_flush_application},
 * {@code invoice_relation}, and {@code invoice_delivery_instruction}.
 *
 * <p>All tenant-owned queries and mutations enforce {@code tenant_id = #{tenantId}}
 * and optimistic CAS without {@code SELECT ... FOR UPDATE}.
 */
public interface InvoiceDomainMapper {

  // --- invoice ---

  Map<String, Object> findInvoiceById(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  Integer findInvoiceVersion(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  int insertInvoice(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("invoiceNo") String invoiceNo,
      @Param("applicationId") long applicationId,
      @Param("provider") String provider,
      @Param("providerInvoiceId") String providerInvoiceId,
      @Param("invoiceType") String invoiceType,
      @Param("blueOrRed") String blueOrRed,
      @Param("amount") BigDecimal amount,
      @Param("taxAmount") BigDecimal taxAmount,
      @Param("status") String status,
      @Param("issuedAt") LocalDateTime issuedAt,
      @Param("version") int version,
      @Param("now") LocalDateTime now);

  int updateInvoiceCas(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("expectedVersion") int expectedVersion,
      @Param("status") String status,
      @Param("providerInvoiceId") String providerInvoiceId,
      @Param("issuedAt") LocalDateTime issuedAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  // --- invoice_application ---

  Map<String, Object> findApplicationById(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId);

  Map<String, Object> findApplicationByNo(
      @Param("tenantId") long tenantId,
      @Param("applicationNo") String applicationNo);

  Integer findApplicationVersion(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId);

  List<Map<String, Object>> listUnknownApplications(@Param("limit") int limit);

  int insertApplication(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("applicationNo") String applicationNo,
      @Param("customerId") long customerId,
      @Param("invoiceType") String invoiceType,
      @Param("title") String title,
      @Param("requestedAmount") BigDecimal requestedAmount,
      @Param("deliveryMode") String deliveryMode,
      @Param("status") String status,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("submittedAt") LocalDateTime submittedAt,
      @Param("version") int version);

  int updateApplicationCas(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId,
      @Param("expectedVersion") int expectedVersion,
      @Param("deliveryMode") String deliveryMode,
      @Param("status") String status,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("submittedAt") LocalDateTime submittedAt);

  // --- invoice_red_flush_application ---

  Map<String, Object> findRedFlushById(
      @Param("tenantId") long tenantId,
      @Param("redFlushApplicationId") long redFlushApplicationId);

  List<Map<String, Object>> listUnknownRedFlushes(@Param("limit") int limit);

  int insertRedFlush(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("applicationNo") String applicationNo,
      @Param("originalInvoiceId") long originalInvoiceId,
      @Param("reason") String reason,
      @Param("requestedAmount") BigDecimal requestedAmount,
      @Param("status") String status,
      @Param("providerRequestNo") String providerRequestNo,
      @Param("createdAt") LocalDateTime createdAt);

  int updateRedFlushStatusCas(
      @Param("tenantId") long tenantId,
      @Param("redFlushApplicationId") long redFlushApplicationId,
      @Param("expectedStatus") String expectedStatus,
      @Param("status") String status,
      @Param("providerRequestNo") String providerRequestNo);

  // --- invoice_relation ---

  List<Map<String, Object>> findRelationsBySourceInvoiceId(
      @Param("tenantId") long tenantId,
      @Param("sourceInvoiceId") long sourceInvoiceId);

  int insertRelation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("sourceInvoiceId") long sourceInvoiceId,
      @Param("targetInvoiceId") long targetInvoiceId,
      @Param("relationType") String relationType);

  // --- invoice_delivery_instruction ---

  Map<String, Object> findDeliveryById(
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId);

  List<Map<String, Object>> findDeliveriesByInvoiceId(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  Integer findDeliveryVersion(
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId);

  int insertDelivery(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("applicationId") long applicationId,
      @Param("deliveryType") String deliveryType,
      @Param("source") String source,
      @Param("templateCode") String templateCode,
      @Param("recipientSetHash") String recipientSetHash,
      @Param("status") String status,
      @Param("requestedAt") LocalDateTime requestedAt,
      @Param("version") int version,
      @Param("now") LocalDateTime now);

  int updateDeliveryCas(
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId,
      @Param("expectedVersion") int expectedVersion,
      @Param("status") String status,
      @Param("sentAt") LocalDateTime sentAt,
      @Param("updatedAt") LocalDateTime updatedAt);
}
