package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis entity for persisted resource-transfer execution saga (resource_transfer columns). */
public class ResourceTransferSagaEntity {
  public long id;
  public long tenantId;
  public long transferId;
  public long agreementId;
  public long fromResourceUnitId;
  public long toResourceUnitId;
  public String status;
  public boolean sourceReleased;
  public String lastError;
  public Instant updatedAt;
}
