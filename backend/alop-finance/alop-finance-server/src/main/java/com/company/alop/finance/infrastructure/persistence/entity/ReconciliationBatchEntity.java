package com.company.alop.finance.infrastructure.persistence.entity;

import java.time.Instant;
import java.time.LocalDate;

public class ReconciliationBatchEntity {
  public long id;
  public long tenantId;
  public String batchNo;
  public String channel;
  public LocalDate statementDate;
  public String status;
  public long totalChannelCount;
  public long totalLocalCount;
  public long matchedCount;
  public long exceptionCount;
  public Instant startedAt;
  public Instant finishedAt;
}
