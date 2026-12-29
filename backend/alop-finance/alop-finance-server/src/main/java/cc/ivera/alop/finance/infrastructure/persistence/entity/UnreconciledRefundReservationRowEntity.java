package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly typed row entity cross-checking stale {@code refund_amount_reservation} against Saga state. */
public class UnreconciledRefundReservationRowEntity {

  private long reservationId;
  private long tenantId;
  private String reservationNo;
  private String refundRequestId;
  private BigDecimal reservedAmount;
  private String currency;
  private LocalDateTime createdAt;
  private Long sagaId;
  private String sagaStatus;
  private String sagaLastError;

  public long getReservationId() {
    return reservationId;
  }

  public void setReservationId(long reservationId) {
    this.reservationId = reservationId;
  }

  public long getTenantId() {
    return tenantId;
  }

  public void setTenantId(long tenantId) {
    this.tenantId = tenantId;
  }

  public String getReservationNo() {
    return reservationNo;
  }

  public void setReservationNo(String reservationNo) {
    this.reservationNo = reservationNo;
  }

  public String getRefundRequestId() {
    return refundRequestId;
  }

  public void setRefundRequestId(String refundRequestId) {
    this.refundRequestId = refundRequestId;
  }

  public BigDecimal getReservedAmount() {
    return reservedAmount;
  }

  public void setReservedAmount(BigDecimal reservedAmount) {
    this.reservedAmount = reservedAmount;
  }

  public String getCurrency() {
    return currency;
  }

  public void setCurrency(String currency) {
    this.currency = currency;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(LocalDateTime createdAt) {
    this.createdAt = createdAt;
  }

  public Long getSagaId() {
    return sagaId;
  }

  public void setSagaId(Long sagaId) {
    this.sagaId = sagaId;
  }

  public String getSagaStatus() {
    return sagaStatus;
  }

  public void setSagaStatus(String sagaStatus) {
    this.sagaStatus = sagaStatus;
  }

  public String getSagaLastError() {
    return sagaLastError;
  }

  public void setSagaLastError(String sagaLastError) {
    this.sagaLastError = sagaLastError;
  }
}
