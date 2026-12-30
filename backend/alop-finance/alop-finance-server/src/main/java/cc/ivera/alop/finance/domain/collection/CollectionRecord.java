package cc.ivera.alop.finance.domain.collection;

import cc.ivera.alop.finance.api.enums.CollectionStatus;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/** Collection record aggregate: allocated + unallocated = amount. */
public class CollectionRecord {

  public long id;
  public long tenantId;
  public String collectionNo;
  public long customerId;
  public String collectionType;
  public String sourceType;
  public long sourceId;
  public String currency;
  public BigDecimal amount;
  public BigDecimal allocatedAmount;
  public BigDecimal unallocatedAmount;
  public Instant collectionDate;
  public CollectionStatus status;
  public int version;
  public transient int persistedVersion;

  public static CollectionRecord create(
      long id, long tenantId, String collectionNo, long customerId, String collectionType,
      String sourceType, long sourceId, String currency, BigDecimal amount, Instant collectionDate) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || sourceId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (collectionNo == null || collectionNo.isBlank() || collectionType == null
        || collectionType.isBlank() || sourceType == null || sourceType.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    String normCurrency = currency == null ? "CNY" : currency.trim().toUpperCase();
    if (normCurrency.length() != 3) {
      throw new BusinessException(FinanceErrors.CURRENCY_MISMATCH);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    CollectionRecord c = new CollectionRecord();
    c.id = id; c.tenantId = tenantId; c.collectionNo = collectionNo.trim();
    c.customerId = customerId; c.collectionType = collectionType.trim().toUpperCase();
    c.sourceType = sourceType.trim().toUpperCase(); c.sourceId = sourceId;
    c.currency = normCurrency; c.amount = scale(amount);
    c.allocatedAmount = scale(BigDecimal.ZERO); c.unallocatedAmount = scale(amount);
    c.collectionDate = collectionDate; c.status = CollectionStatus.OPEN; c.version = 0;
    c.persistedVersion = 0;
    return c;
  }

  public static CollectionRecord rehydrate(
      long id, long tenantId, String collectionNo, long customerId, String collectionType,
      String sourceType, long sourceId, String currency, BigDecimal amount,
      BigDecimal allocatedAmount, BigDecimal unallocatedAmount, Instant collectionDate,
      CollectionStatus status, int version) {
    CollectionRecord c = new CollectionRecord();
    c.id = id; c.tenantId = tenantId; c.collectionNo = collectionNo; c.customerId = customerId;
    c.collectionType = collectionType; c.sourceType = sourceType; c.sourceId = sourceId;
    c.currency = currency; c.amount = scale(amount); c.allocatedAmount = scale(allocatedAmount);
    c.unallocatedAmount = scale(unallocatedAmount); c.collectionDate = collectionDate;
    c.status = status; c.version = version; c.persistedVersion = version;
    return c;
  }

  public void allocate(BigDecimal value) {
    BigDecimal v = normalizePositive(value);
    if (v.compareTo(unallocatedAmount) > 0) {
      throw new BusinessException(FinanceErrors.ALLOCATION_EXCEEDS);
    }
    allocatedAmount = scale(allocatedAmount.add(v));
    unallocatedAmount = scale(unallocatedAmount.subtract(v));
    status = unallocatedAmount.signum() == 0 ? CollectionStatus.ALLOCATED : CollectionStatus.PARTIAL;
    version++;
  }

  public void reverseAllocation(BigDecimal value) {
    BigDecimal v = normalizePositive(value);
    if (v.compareTo(allocatedAmount) > 0) {
      throw new BusinessException(FinanceErrors.ALLOCATION_EXCEEDS);
    }
    allocatedAmount = scale(allocatedAmount.subtract(v));
    unallocatedAmount = scale(unallocatedAmount.add(v));
    status = allocatedAmount.signum() == 0 ? CollectionStatus.OPEN : CollectionStatus.PARTIAL;
    version++;
  }

  private static BigDecimal normalizePositive(BigDecimal value) {
    if (value == null || value.signum() <= 0 || value.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    return scale(value);
  }

  private static BigDecimal scale(BigDecimal value) {
    return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
  }
}
