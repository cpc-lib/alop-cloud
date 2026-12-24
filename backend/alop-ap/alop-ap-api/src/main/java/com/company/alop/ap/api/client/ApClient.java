package com.company.alop.ap.api.client;

import com.company.alop.ap.api.dto.CreatePaymentRequest;
import com.company.alop.ap.api.dto.CreateSupplierRequest;
import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.api.enums.PaymentRequestStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Public API client contract for Accounts Payable (AP) operations. */
public interface ApClient {

  record SupplierDto(
      long id,
      long tenantId,
      String supplierNo,
      String supplierName,
      String supplierType,
      String taxNo,
      String bankName,
      String status,
      int version) {}

  record PayableDto(
      long id,
      long tenantId,
      String payableNo,
      long supplierId,
      String sourceType,
      long sourceId,
      String currency,
      BigDecimal payableAmount,
      BigDecimal paidAmount,
      BigDecimal outstandingAmount,
      LocalDate dueDate,
      PayableStatus status,
      int version) {}

  record PaymentRequestDto(
      long id,
      long tenantId,
      String requestNo,
      long supplierId,
      String currency,
      BigDecimal requestedAmount,
      PaymentRequestStatus status,
      int version) {}

  SupplierDto createSupplier(long tenantId, CreateSupplierRequest request, String idempotencyKey);

  List<SupplierDto> listSuppliers(long tenantId);

  Optional<PayableDto> getPayable(long tenantId, long payableId);

  List<PayableDto> listPayables(long tenantId, Long supplierId, PayableStatus status);

  PaymentRequestDto createPaymentRequest(
      long tenantId, CreatePaymentRequest request, String idempotencyKey);
}
