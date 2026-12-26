package cc.ivera.alop.notification.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code notification_delivery_attempt} rows. */
public class NotificationDeliveryAttemptRowEntity {
  private Long deliveryId;
  private Integer attemptNo;

  public Long getDeliveryId() { return deliveryId; }
  public void setDeliveryId(Long deliveryId) { this.deliveryId = deliveryId; }
  public Integer getAttemptNo() { return attemptNo; }
  public void setAttemptNo(Integer attemptNo) { this.attemptNo = attemptNo; }
}
