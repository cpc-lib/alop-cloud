package cc.ivera.alop.ap.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code payout_order} rows. */
public class PayoutOrderRowEntity {
  private Long id;
  private Long tenantId;
  private String payoutNo;
  private Long requestId;
  private String channel;
  private String providerRequestNo;
  private String providerStatus;
  private BigDecimal amount;
  private String currency;
  private String status;
  private LocalDateTime unknownSince;
  private LocalDateTime lastQueryAt;
  private Integer queryCount;
  private Integer version;
  private Boolean reservationHeld;
  private Boolean lateSuccess;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getPayoutNo() { return payoutNo; }
  public void setPayoutNo(String payoutNo) { this.payoutNo = payoutNo; }
  public Long getRequestId() { return requestId; }
  public void setRequestId(Long requestId) { this.requestId = requestId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public String getProviderRequestNo() { return providerRequestNo; }
  public void setProviderRequestNo(String providerRequestNo) { this.providerRequestNo = providerRequestNo; }
  public String getProviderStatus() { return providerStatus; }
  public void setProviderStatus(String providerStatus) { this.providerStatus = providerStatus; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal amount) { this.amount = amount; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public LocalDateTime getUnknownSince() { return unknownSince; }
  public void setUnknownSince(LocalDateTime unknownSince) { this.unknownSince = unknownSince; }
  public LocalDateTime getLastQueryAt() { return lastQueryAt; }
  public void setLastQueryAt(LocalDateTime lastQueryAt) { this.lastQueryAt = lastQueryAt; }
  public Integer getQueryCount() { return queryCount; }
  public void setQueryCount(Integer queryCount) { this.queryCount = queryCount; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer version) { this.version = version; }
  public Boolean getReservationHeld() { return reservationHeld; }
  public void setReservationHeld(Boolean reservationHeld) { this.reservationHeld = reservationHeld; }
  public Boolean getLateSuccess() { return lateSuccess; }
  public void setLateSuccess(Boolean lateSuccess) { this.lateSuccess = lateSuccess; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
