package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis persistence entity for agreement_snapshot. */
public class AgreementSnapshotEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public int snapshotVersion;
  public String snapshotType;
  public String payload;
  public Instant createdAt;
}
