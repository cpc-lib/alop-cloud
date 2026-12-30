package cc.ivera.alop.crm.domain.customer;

import cc.ivera.alop.crm.api.enums.CustomerStatus;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Customer aggregate root with blacklist, merge and verification semantics. */
public class Customer {

  public long id;
  public long tenantId;
  public String customerNo;
  public String customerType;
  public String customerName;
  public String phoneCiphertext;
  public String phoneHash;
  public String email;
  public String companyName;
  public String source;
  public String customerLevel;
  public String creditLevel;
  public Long ownerUserId;
  public Long ownerTeamId;
  public CustomerStatus status;
  public Long mergedToCustomerId;
  public int version;
  public transient int persistedVersion;
  public Instant createdAt;
  public Instant updatedAt;
  public Instant emailVerifiedAt;
  public Instant phoneVerifiedAt;

  public static Customer create(
      long id, long tenantId, String customerNo, String customerType, String customerName,
      String phoneCiphertext, String phoneHash, String email, String companyName, String source,
      Long ownerUserId, Long ownerTeamId, Instant now) {
    if (id <= 0 || tenantId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (customerNo == null || customerNo.isBlank()
        || customerType == null || customerType.isBlank()
        || customerName == null || customerName.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    Customer c = new Customer();
    c.id = id;
    c.tenantId = tenantId;
    c.customerNo = customerNo.trim();
    c.customerType = customerType.trim();
    c.customerName = customerName.trim();
    c.phoneCiphertext = phoneCiphertext;
    c.phoneHash = phoneHash;
    c.email = email;
    c.companyName = companyName;
    c.source = source;
    c.ownerUserId = ownerUserId;
    c.ownerTeamId = ownerTeamId;
    c.status = CustomerStatus.ACTIVE;
    c.version = 0;
    c.createdAt = now;
    c.updatedAt = now;
    return c;
  }

  public static Customer rehydrate(
      long id, long tenantId, String customerNo, String customerType, String customerName,
      String phoneCiphertext, String phoneHash, String email, String companyName, String source,
      String customerLevel, String creditLevel, Long ownerUserId, Long ownerTeamId,
      CustomerStatus status, Long mergedToCustomerId, int version, Instant createdAt,
      Instant updatedAt, Instant emailVerifiedAt, Instant phoneVerifiedAt) {
    Customer c = new Customer();
    c.id = id;
    c.tenantId = tenantId;
    c.customerNo = customerNo;
    c.customerType = customerType;
    c.customerName = customerName;
    c.phoneCiphertext = phoneCiphertext;
    c.phoneHash = phoneHash;
    c.email = email;
    c.companyName = companyName;
    c.source = source;
    c.customerLevel = customerLevel;
    c.creditLevel = creditLevel;
    c.ownerUserId = ownerUserId;
    c.ownerTeamId = ownerTeamId;
    c.status = status;
    c.mergedToCustomerId = mergedToCustomerId;
    c.version = version;
    c.persistedVersion = version;
    c.createdAt = createdAt;
    c.updatedAt = updatedAt;
    c.emailVerifiedAt = emailVerifiedAt;
    c.phoneVerifiedAt = phoneVerifiedAt;
    return c;
  }

  public void deactivate(Instant now) {
    if (status != CustomerStatus.ACTIVE) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = CustomerStatus.INACTIVE;
    touch(now);
  }

  public void reactivate(Instant now) {
    if (status != CustomerStatus.INACTIVE) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = CustomerStatus.ACTIVE;
    touch(now);
  }

  public void blacklist(Instant now) {
    if (status == CustomerStatus.MERGED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = CustomerStatus.BLACKLISTED;
    touch(now);
  }

  public void unblacklist(Instant now) {
    if (status != CustomerStatus.BLACKLISTED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = CustomerStatus.ACTIVE;
    touch(now);
  }

  public void mergeInto(long targetCustomerId, Instant now) {
    if (targetCustomerId <= 0 || targetCustomerId == id || status == CustomerStatus.MERGED) {
      throw new BusinessException(CrmErrors.MERGE_CONFLICT);
    }
    status = CustomerStatus.MERGED;
    mergedToCustomerId = targetCustomerId;
    touch(now);
  }

  public void verifyPhone(Instant now) {
    this.phoneVerifiedAt = Objects.requireNonNull(now, "now must not be null");
    touch(now);
  }

  public void verifyEmail(Instant now) {
    this.emailVerifiedAt = Objects.requireNonNull(now, "now must not be null");
    touch(now);
  }

  public Long changeOwner(Long newOwnerId, Long newOwnerTeamId, Instant now) {
    Long old = this.ownerUserId;
    this.ownerUserId = newOwnerId;
    this.ownerTeamId = newOwnerTeamId;
    touch(now);
    return old;
  }

  private void touch(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    version++;
    updatedAt = now;
  }
}
