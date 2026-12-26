package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Strongly-typed MyBatis persistence entity for {@code reconciliation_item}. */
public class ReconciliationItemEntity {
  private Long id;
  private Long tenantId;
  private Long batchId;
  private String channelTradeNo;
  private String paymentNo;
  private BigDecimal channelAmount;
  private BigDecimal localAmount;
  private String channelStatus;
  private String localStatus;
  private String resultType;
  private Long exceptionId;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public Long getBatchId() { return batchId; }
  public void setBatchId(Long batchId) { this.batchId = batchId; }
  public String getChannelTradeNo() { return channelTradeNo; }
  public void setChannelTradeNo(String channelTradeNo) { this.channelTradeNo = channelTradeNo; }
  public String getPaymentNo() { return paymentNo; }
  public void setPaymentNo(String paymentNo) { this.paymentNo = paymentNo; }
  public BigDecimal getChannelAmount() { return channelAmount; }
  public void setChannelAmount(BigDecimal channelAmount) { this.channelAmount = channelAmount; }
  public BigDecimal getLocalAmount() { return localAmount; }
  public void setLocalAmount(BigDecimal localAmount) { this.localAmount = localAmount; }
  public String getChannelStatus() { return channelStatus; }
  public void setChannelStatus(String channelStatus) { this.channelStatus = channelStatus; }
  public String getLocalStatus() { return localStatus; }
  public void setLocalStatus(String localStatus) { this.localStatus = localStatus; }
  public String getResultType() { return resultType; }
  public void setResultType(String resultType) { this.resultType = resultType; }
  public Long getExceptionId() { return exceptionId; }
  public void setExceptionId(Long exceptionId) { this.exceptionId = exceptionId; }
}
