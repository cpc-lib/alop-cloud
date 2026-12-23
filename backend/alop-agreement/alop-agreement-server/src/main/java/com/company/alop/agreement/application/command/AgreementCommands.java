package com.company.alop.agreement.application.command;

import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.domain.model.AgreementClosureFacts;
import java.math.BigDecimal;
import java.time.Instant;

/** Agreement lifecycle commands (POST /api/admin/v1/agreements/**). */
public final class AgreementCommands {

  private AgreementCommands() {}

  public record CreateAgreementCommand(
      long tenantId, String agreementNo, AgreementType agreementType, long customerId,
      long sourceQuotationVersionId, long sourceReservationId, Long previousAgreementId,
      Instant startTime, Instant endTime, String currency, BigDecimal totalAmount,
      BigDecimal depositAmount, Instant now) {}

  public record SubmitAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record ApproveAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record RejectAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, String reason, Instant now) {}

  public record StartSignatureCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record SignAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, String requestId,
      String signMethod, String provider, Long signedFileId, String fileSha256,
      Instant signedAt, Instant now) {}

  public record ActivateAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record MarkExpiringCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record ExpireAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record RequestTerminationCommand(
      long tenantId, long agreementId, int expectedVersion, Instant effectiveDate,
      String reason, Instant now) {}

  public record TerminateAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, Instant now) {}

  public record CloseAgreementCommand(
      long tenantId, long agreementId, int expectedVersion, AgreementClosureFacts facts,
      String reason, Instant now) {}
}
