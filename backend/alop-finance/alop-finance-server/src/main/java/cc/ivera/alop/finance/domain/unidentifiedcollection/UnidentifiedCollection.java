package cc.ivera.alop.finance.domain.unidentifiedcollection;

import cc.ivera.alop.finance.api.enums.UnidentifiedCollectionStatus;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

public class UnidentifiedCollection {

  public long id;
  public long tenantId;
  public String sourceType;
  public long sourceId;
  public String payerNameRaw;
  public String currency;
  public BigDecimal amount;
  public Instant receivedAt;
  public UnidentifiedCollectionStatus status;
  public Long claimedCustomerId;
  public Long claimedAgreementId;
  public Long resultingCollectionId;
  public Long claimedBy;
  public Instant claimedAt;
  public String claimReason;
  public int version;
  public transient int persistedVersion;

  public static UnidentifiedCollection create(
      long id, long tenantId, String sourceType, long sourceId, String payerNameRaw,
      String currency, BigDecimal amount, Instant receivedAt) {
    if (id <= 0 || tenantId <= 0 || sourceId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (sourceType == null || sourceType.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    UnidentifiedCollection u = new UnidentifiedCollection();
    u.id = id; u.tenantId = tenantId; u.sourceType = sourceType.trim().toUpperCase();
    u.sourceId = sourceId; u.payerNameRaw = payerNameRaw;
    u.currency = currency == null ? "CNY" : currency.trim().toUpperCase();
    u.amount = scale(amount); u.receivedAt = receivedAt;
    u.status = UnidentifiedCollectionStatus.OPEN; u.version = 0; u.persistedVersion = 0;
    return u;
  }

  public static UnidentifiedCollection rehydrate(
      long id, long tenantId, String sourceType, long sourceId, String payerNameRaw,
      String currency, BigDecimal amount, Instant receivedAt, UnidentifiedCollectionStatus status,
      Long claimedCustomerId, Long claimedAgreementId, Long resultingCollectionId,
      Long claimedBy, Instant claimedAt, String claimReason, int version) {
    UnidentifiedCollection u = new UnidentifiedCollection();
    u.id = id; u.tenantId = tenantId; u.sourceType = sourceType; u.sourceId = sourceId;
    u.payerNameRaw = payerNameRaw; u.currency = currency; u.amount = scale(amount);
    u.receivedAt = receivedAt; u.status = status; u.claimedCustomerId = claimedCustomerId;
    u.claimedAgreementId = claimedAgreementId; u.resultingCollectionId = resultingCollectionId;
    u.claimedBy = claimedBy; u.claimedAt = claimedAt; u.claimReason = claimReason; u.version = version;
    u.persistedVersion = version;
    return u;
  }

  public void proposeMatch() {
    if (status != UnidentifiedCollectionStatus.OPEN) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = UnidentifiedCollectionStatus.MATCH_CANDIDATE;
    version++;
  }

  public void submitClaim() {
    if (status != UnidentifiedCollectionStatus.OPEN && status != UnidentifiedCollectionStatus.MATCH_CANDIDATE) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = UnidentifiedCollectionStatus.CLAIM_PENDING_APPROVAL;
    version++;
  }

  public void claim(long customerId, Long agreementId, long resultingCollectionId, long operatorId, String reason, Instant now) {
    if (status != UnidentifiedCollectionStatus.CLAIM_PENDING_APPROVAL) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (customerId <= 0 || resultingCollectionId <= 0 || operatorId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    claimedCustomerId = customerId;
    claimedAgreementId = agreementId;
    this.resultingCollectionId = resultingCollectionId;
    claimedBy = operatorId;
    claimedAt = now;
    claimReason = reason.trim();
    status = UnidentifiedCollectionStatus.CLAIMED;
    version++;
  }

  public void requestRefund() {
    if (status != UnidentifiedCollectionStatus.OPEN) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = UnidentifiedCollectionStatus.REFUND_PENDING;
    version++;
  }

  public void refund(String reason, Instant now) {
    if (status != UnidentifiedCollectionStatus.REFUND_PENDING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    claimReason = reason == null ? null : reason.trim();
    claimedAt = now;
    status = UnidentifiedCollectionStatus.REFUNDED;
    version++;
  }

  public void close() {
    if (status != UnidentifiedCollectionStatus.CLAIMED && status != UnidentifiedCollectionStatus.REFUNDED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = UnidentifiedCollectionStatus.CLOSED;
    version++;
  }

  public void reopen(String reason) {
    if (status != UnidentifiedCollectionStatus.CLAIMED && status != UnidentifiedCollectionStatus.REFUNDED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    claimReason = reason == null ? null : reason.trim();
    claimedCustomerId = null;
    claimedAgreementId = null;
    resultingCollectionId = null;
    claimedBy = null;
    claimedAt = null;
    status = UnidentifiedCollectionStatus.OPEN;
    version++;
  }

  private static BigDecimal scale(BigDecimal value) {
    return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
  }
}
