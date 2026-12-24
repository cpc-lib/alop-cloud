package com.company.alop.ap.domain.policy;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Pure domain policy classifying non-terminal payables into aging buckets by dueDate.
 */
public final class PayableAgingPolicy {

  public enum Bucket {
    CURRENT,
    DAYS_1_30,
    DAYS_31_60,
    DAYS_61_90,
    OVER_90
  }

  public Bucket classify(LocalDate dueDate, LocalDate asOf) {
    Objects.requireNonNull(dueDate, "dueDate must not be null");
    Objects.requireNonNull(asOf, "asOf must not be null");
    long overdueDays = ChronoUnit.DAYS.between(dueDate, asOf);
    if (overdueDays <= 0) {
      return Bucket.CURRENT;
    }
    if (overdueDays <= 30) {
      return Bucket.DAYS_1_30;
    }
    if (overdueDays <= 60) {
      return Bucket.DAYS_31_60;
    }
    if (overdueDays <= 90) {
      return Bucket.DAYS_61_90;
    }
    return Bucket.OVER_90;
  }
}
