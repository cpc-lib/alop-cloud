package cc.ivera.alop.invoice.infrastructure.persistence.mapper;

import cc.ivera.alop.invoice.infrastructure.persistence.entity.DeliveryInstructionRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.DeliveryRecipientRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceApplicationItemRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceApplicationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceItemRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceProviderFileRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.RedFlushApplicationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.TenantInvoiceProviderConfigRowEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for invoice applications, blue/red invoices, deliveries, and readiness probe. */
public interface InvoiceMapper {

  int insertApplication(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("applicationNo") String applicationNo,
      @Param("customerId") long customerId,
      @Param("invoiceType") String invoiceType,
      @Param("title") String title,
      @Param("requestedAmount") BigDecimal requestedAmount,
      @Param("submittedBy") Long submittedBy,
      @Param("submittedAt") LocalDateTime submittedAt);

  int insertApplicationItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId,
      @Param("allocationId") long allocationId,
      @Param("requestedAmount") BigDecimal requestedAmount);

  int issueApplicationCas(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId,
      @Param("expectedVersion") int expectedVersion);

  int insertBlueInvoice(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("invoiceNo") String invoiceNo,
      @Param("applicationId") long applicationId,
      @Param("provider") String provider,
      @Param("invoiceType") String invoiceType,
      @Param("amount") BigDecimal amount,
      @Param("taxAmount") BigDecimal taxAmount,
      @Param("operatorId") Long operatorId,
      @Param("now") LocalDateTime now);

  int insertInvoiceItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("itemName") String itemName,
      @Param("taxRate") BigDecimal taxRate,
      @Param("amount") BigDecimal amount,
      @Param("taxAmount") BigDecimal taxAmount);

  InvoiceApplicationRowEntity findApplicationById(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId);

  List<InvoiceApplicationRowEntity> listApplications(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit);

  List<InvoiceApplicationRowEntity> listCustomerApplications(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("limit") int limit);

  List<InvoiceRowEntity> listInvoices(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit);

  InvoiceRowEntity findInvoiceById(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  InvoiceRowEntity findCustomerInvoiceById(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("customerId") long customerId);

  List<InvoiceItemRowEntity> listInvoiceItems(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  List<InvoiceApplicationItemRowEntity> listApplicationItems(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId);

  InvoiceProviderFileRowEntity findProviderFileByInvoiceId(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  int insertProviderFile(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("provider") String provider,
      @Param("providerSerialNo") String providerSerialNo,
      @Param("pdfUrl") String pdfUrl,
      @Param("ofdUrl") String ofdUrl,
      @Param("xmlUrl") String xmlUrl,
      @Param("imgUrls") String imgUrls,
      @Param("urlSource") String urlSource,
      @Param("syncedAt") LocalDateTime syncedAt);

  int updateProviderFile(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("provider") String provider,
      @Param("providerSerialNo") String providerSerialNo,
      @Param("pdfUrl") String pdfUrl,
      @Param("ofdUrl") String ofdUrl,
      @Param("xmlUrl") String xmlUrl,
      @Param("imgUrls") String imgUrls,
      @Param("urlSource") String urlSource,
      @Param("syncedAt") LocalDateTime syncedAt);

  InvoiceRowEntity findInvoiceByOrderNoOrSerial(
      @Param("tenantId") long tenantId,
      @Param("orderNo") String orderNo,
      @Param("serialNo") String serialNo);

  TenantInvoiceProviderConfigRowEntity findActiveProviderConfig(
      @Param("tenantId") long tenantId,
      @Param("providerCode") String providerCode);

  InvoiceApplicationRowEntity findApplicationByOrderNo(
      @Param("orderNo") String orderNo);

  int redFlushInvoiceCas(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  int redFlushInvoiceWithoutVersion(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("updatedAt") LocalDateTime updatedAt);

  int insertInvoiceRelation(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("sourceInvoiceId") long sourceInvoiceId,
      @Param("targetInvoiceId") long targetInvoiceId);

  String findInvoiceStatusScoped(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("scopeMode") String scopeMode,
      @Param("scopeUserId") Long scopeUserId);

  InvoiceApplicationRowEntity findApplicationStatusAndVersion(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId);

  int submitApplicationCas(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId,
      @Param("operatorId") long operatorId,
      @Param("expectedVersion") int expectedVersion,
      @Param("submittedAt") LocalDateTime submittedAt);

  InvoiceRowEntity findInvoiceAppAndNoScoped(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("scopeMode") String scopeMode,
      @Param("scopeUserId") Long scopeUserId);

  int insertDeliveryInstruction(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId,
      @Param("applicationId") long applicationId,
      @Param("deliveryType") String deliveryType,
      @Param("parentInstructionId") Long parentInstructionId,
      @Param("templateCode") String templateCode,
      @Param("subjectSnapshot") String subjectSnapshot,
      @Param("recipientSetHash") String recipientSetHash,
      @Param("requestedBy") long requestedBy,
      @Param("now") LocalDateTime now);

  int insertDeliveryRecipient(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId,
      @Param("recipientType") String recipientType,
      @Param("emailCiphertext") String emailCiphertext,
      @Param("emailHash") String emailHash,
      @Param("displayName") String displayName,
      @Param("createdAt") LocalDateTime createdAt);

  List<DeliveryInstructionRowEntity> listEmailDeliveries(
      @Param("tenantId") long tenantId,
      @Param("invoiceId") long invoiceId);

  DeliveryInstructionRowEntity findDeliveryInstructionDetail(
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId);

  List<DeliveryRecipientRowEntity> listDeliveryRecipients(
      @Param("tenantId") long tenantId,
      @Param("instructionId") long instructionId);

  List<InvoiceApplicationRowEntity> listUnknownApplications(@Param("limit") int limit);

  int resolveUnknownApplicationCas(
      @Param("tenantId") long tenantId,
      @Param("applicationId") long applicationId,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion);

  List<RedFlushApplicationRowEntity> listUnknownRedFlushApplications(@Param("limit") int limit);

  int resolveUnknownRedFlushApplicationCas(
      @Param("tenantId") long tenantId,
      @Param("redAppId") long redAppId,
      @Param("status") String status);

  List<InvoiceRowEntity> listCustomerInvoices(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  long countOpenInvoiceApplications(@Param("tenantId") long tenantId);

  long countOpenRedFlushApplications(@Param("tenantId") long tenantId);
}
