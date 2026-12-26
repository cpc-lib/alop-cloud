package cc.ivera.alop.reservation.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code reservation_item} rows. */
public class ReservationItemRowEntity {
  private Long id;
  private Long resourceUnitId;
  private Long offeringId;
  private LocalDateTime startTime;
  private LocalDateTime endTime;
  private BigDecimal quotedPrice;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getResourceUnitId() { return resourceUnitId; }
  public void setResourceUnitId(Long resourceUnitId) { this.resourceUnitId = resourceUnitId; }
  public Long getOfferingId() { return offeringId; }
  public void setOfferingId(Long offeringId) { this.offeringId = offeringId; }
  public LocalDateTime getStartTime() { return startTime; }
  public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
  public LocalDateTime getEndTime() { return endTime; }
  public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
  public BigDecimal getQuotedPrice() { return quotedPrice; }
  public void setQuotedPrice(BigDecimal quotedPrice) { this.quotedPrice = quotedPrice; }
}
