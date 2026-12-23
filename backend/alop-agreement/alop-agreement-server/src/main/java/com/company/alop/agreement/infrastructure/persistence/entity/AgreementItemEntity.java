package com.company.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

/** MyBatis persistence entity for agreement_item. */
public class AgreementItemEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public long resourceUnitId;
  public long offeringId;
  public Instant startTime;
  public Instant endTime;
  public BigDecimal unitPrice;
  public BigDecimal quantity;
  public BigDecimal discountAmount;
  public BigDecimal amount;
  public Instant effectiveFrom;
  public Instant effectiveTo;
  public String status;
  public BigDecimal chargeableAreaSnapshot;
  public String propertyFeeRate;
  public String propertyFeePeriod;
  public String utilityMeterRefs;
  public String utilityTariffPolicyId;
  public String parkingProfileSnapshot;
}
