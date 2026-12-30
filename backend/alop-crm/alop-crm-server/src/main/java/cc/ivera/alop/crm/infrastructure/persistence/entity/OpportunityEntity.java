package cc.ivera.alop.crm.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class OpportunityEntity {
  public long id;
  public long tenantId;
  public String opportunityNo;
  public long customerId;
  public String opportunityType;
  public BigDecimal budgetMin;
  public BigDecimal budgetMax;
  public BigDecimal requiredAreaMin;
  public BigDecimal requiredAreaMax;
  public Instant expectedStart;
  public Instant expectedEnd;
  public String preferredRegion;
  public Long ownerUserId;
  public String stage;
  public Instant stageEnterAt;
  public String lostReasonCode;
  public String lostReason;
  public int version;
  public int expectedVersion;
}
