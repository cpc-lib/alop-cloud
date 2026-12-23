package com.company.alop.asset.domain.meter;

import com.company.alop.asset.domain.model.ScheduleInterval;
import java.math.BigDecimal;
import java.math.RoundingMode;

public final class MeterReading {
  public enum Status { DRAFT, SUBMITTED, VERIFIED, REVIEW_REQUIRED, REJECTED, BILLED, CORRECTED }

  private final long id;
  private final long tenantId;
  private final long meterId;
  private final ScheduleInterval period;
  private final BigDecimal previous;
  private final BigDecimal current;
  private final BigDecimal consumption;
  private final int versionNo;
  private final Long supersedesReadingId;
  private Status status;

  private MeterReading(long id, long tenantId, long meterId, ScheduleInterval period,
      BigDecimal previous, BigDecimal current, BigDecimal multiplier, int versionNo, Long supersedesReadingId) {
    if (id <= 0 || tenantId <= 0 || meterId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (previous == null || current == null || current.compareTo(previous) < 0) {
      throw new IllegalArgumentException("current reading must not be below previous reading");
    }
    if (multiplier == null || multiplier.signum() <= 0) throw new IllegalArgumentException("multiplier must be positive");
    this.id = id; this.tenantId = tenantId; this.meterId = meterId; this.period = period;
    this.previous = previous; this.current = current;
    this.consumption = current.subtract(previous).multiply(multiplier).setScale(6, RoundingMode.HALF_UP);
    this.versionNo = versionNo; this.supersedesReadingId = supersedesReadingId; this.status = Status.DRAFT;
  }

  public static MeterReading draft(long id, long tenantId, long meterId, ScheduleInterval period,
      BigDecimal previous, BigDecimal current, BigDecimal multiplier, int versionNo, Long supersedesReadingId) {
    return new MeterReading(id, tenantId, meterId, period, previous, current, multiplier, versionNo, supersedesReadingId);
  }

  public void submit() { transition(Status.DRAFT, Status.SUBMITTED); }
  public void verify() { if (status != Status.SUBMITTED && status != Status.REVIEW_REQUIRED) throw invalid(); status = Status.VERIFIED; }
  public void markBilled() { transition(Status.VERIFIED, Status.BILLED); }

  public Correction correct(long newId, BigDecimal newPrevious, BigDecimal newCurrent, BigDecimal multiplier) {
    if (status != Status.VERIFIED && status != Status.BILLED) throw invalid();
    status = Status.CORRECTED;
    MeterReading replacement = new MeterReading(newId, tenantId, meterId, period,
        newPrevious, newCurrent, multiplier, versionNo + 1, id);
    return new Correction(this, replacement);
  }

  private void transition(Status expected, Status target) {
    if (status != expected) throw invalid();
    status = target;
  }

  private IllegalStateException invalid() { return new IllegalStateException("INVALID_METER_READING_STATE"); }
  public record Correction(MeterReading oldReading, MeterReading newReading) { }
  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long meterId() { return meterId; }
  public ScheduleInterval period() { return period; }
  public BigDecimal previous() { return previous; }
  public BigDecimal current() { return current; }
  public BigDecimal consumption() { return consumption; }
  public int versionNo() { return versionNo; }
  public Long supersedesReadingId() { return supersedesReadingId; }
  public Status status() { return status; }
}
