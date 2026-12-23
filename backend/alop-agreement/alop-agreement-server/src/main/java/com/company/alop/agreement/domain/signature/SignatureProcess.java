package com.company.alop.agreement.domain.signature;

import com.company.alop.agreement.domain.model.AgreementErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Electronic/offline signature process bound 1:1 to an agreement. */
public class SignatureProcess {

  public enum Status { INITIATED, IN_PROGRESS, SIGNED, FAILED, CANCELLED }

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final String provider;
  private String providerProcessNo;
  private Status status;
  private Long signedFileId;
  private String fileSha256;
  private final Instant createdAt;
  private Instant updatedAt;

  private SignatureProcess(
      long id, long tenantId, long agreementId, String provider, String providerProcessNo,
      Status status, Long signedFileId, String fileSha256, Instant createdAt, Instant updatedAt) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.provider = provider;
    this.providerProcessNo = providerProcessNo;
    this.status = status;
    this.signedFileId = signedFileId;
    this.fileSha256 = fileSha256;
    this.createdAt = createdAt;
    this.updatedAt = updatedAt;
  }

  public static SignatureProcess create(
      long id, long tenantId, long agreementId, String provider, String signMethod, Instant now) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0) {
      throw new IllegalArgumentException("Signature identifiers must be positive");
    }
    if (signMethod == null || (!"ELECTRONIC".equalsIgnoreCase(signMethod)
        && !"OFFLINE".equalsIgnoreCase(signMethod))) {
      throw new IllegalArgumentException("signMethod must be ELECTRONIC or OFFLINE");
    }
    String normProvider = provider == null || provider.isBlank() ? "OFFLINE" : provider.trim();
    Objects.requireNonNull(now, "now must not be null");
    return new SignatureProcess(
        id, tenantId, agreementId, normProvider, null, Status.INITIATED, null, null, now, now);
  }

  public static SignatureProcess rehydrate(
      long id, long tenantId, long agreementId, String provider, String providerProcessNo,
      Status status, Long signedFileId, String fileSha256, Instant createdAt, Instant updatedAt) {
    return new SignatureProcess(
        id, tenantId, agreementId, provider, providerProcessNo, status, signedFileId,
        fileSha256, createdAt, updatedAt);
  }

  public void start(String providerProcessNo, Instant now) {
    if (status != Status.INITIATED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGNATURE_INVALID);
    }
    this.providerProcessNo = providerProcessNo;
    this.status = Status.IN_PROGRESS;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void markSigned(long signedFileId, String sha256, Instant now) {
    if (status == Status.SIGNED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_ALREADY_SIGNED);
    }
    if (status != Status.IN_PROGRESS) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGNATURE_INVALID);
    }
    if (sha256 == null || !sha256.matches("[0-9a-fA-F]{64}")) {
      throw new IllegalArgumentException("fileSha256 must be a 64-char hex digest");
    }
    this.status = Status.SIGNED;
    this.signedFileId = signedFileId;
    this.fileSha256 = sha256.toLowerCase();
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void fail(String reason, Instant now) {
    if (status == Status.SIGNED || status == Status.CANCELLED) {
      throw new BusinessException(AgreementErrors.AGREEMENT_SIGNATURE_INVALID);
    }
    this.status = Status.FAILED;
    this.providerProcessNo = reason == null ? providerProcessNo : providerProcessNo;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public String provider() { return provider; }
  public String providerProcessNo() { return providerProcessNo; }
  public Status status() { return status; }
  public Long signedFileId() { return signedFileId; }
  public String fileSha256() { return fileSha256; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
