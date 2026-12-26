package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis projection for {@code refund_reservation_target} rows. */
public class RefundReservationTargetRowEntity {
  private String targetType;
  private Long targetId;
  private BigDecimal reservedAmount;

  public String getTargetType() { return targetType; }
  public void setTargetType(String targetType) { this.targetType = targetType; }
  public Long getTargetId() { return targetId; }
  public void setTargetId(Long targetId) { this.targetId = targetId; }
  public BigDecimal getReservedAmount() { return reservedAmount; }
  public void setReservedAmount(BigDecimal reservedAmount) { this.reservedAmount = reservedAmount; }
}
