package com.company.alop.crm.domain.customer;

import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Customer contact with V6.4 notification verification and billing-contact semantics. */
public class CustomerContact {

  public long id;
  public long tenantId;
  public long customerId;
  public String name;
  public String phoneCiphertext;
  public String phoneHash;
  public String email;
  public String positionName;
  public boolean primary;
  public boolean billingContact;
  public boolean receiveTransactionalNotification;
  public String status;
  public Instant emailVerifiedAt;
  public Instant phoneVerifiedAt;

  public static CustomerContact create(
      long id, long tenantId, long customerId, String name, String phoneCiphertext,
      String phoneHash, String email, String positionName, boolean primary, Instant now) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (name == null || name.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    CustomerContact c = new CustomerContact();
    c.id = id;
    c.tenantId = tenantId;
    c.customerId = customerId;
    c.name = name.trim();
    c.phoneCiphertext = phoneCiphertext;
    c.phoneHash = phoneHash;
    c.email = email;
    c.positionName = positionName;
    c.primary = primary;
    c.billingContact = false;
    c.receiveTransactionalNotification = true;
    c.status = "ACTIVE";
    return c;
  }

  public void markBillingContact() {
    if (!"ACTIVE".equals(status)) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    this.billingContact = true;
  }

  public void verifyPhone(Instant now) {
    this.phoneVerifiedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void verifyEmail(Instant now) {
    this.emailVerifiedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public void disableReceiveTransactionalNotification() {
    this.receiveTransactionalNotification = false;
  }

  public boolean canReceiveTransactionalNotification() {
    return "ACTIVE".equals(status) && receiveTransactionalNotification;
  }
}
