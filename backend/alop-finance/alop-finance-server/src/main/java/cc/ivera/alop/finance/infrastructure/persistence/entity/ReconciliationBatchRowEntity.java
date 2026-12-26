package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for {@code reconciliation_batch} in reconciliation center. */
public class ReconciliationBatchRowEntity {
  private Long id;
  private Long tenantId;
  private String batchNo;
  private String channel;
  private LocalDate statementDate;
  private String status;
  private Long totalChannelCount;
  private Long totalLocalCount;
  private Long matchedCount;
  private Long exceptionCount;
  private LocalDateTime startedAt;
  private LocalDateTime finishedAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getBatchNo() { return batchNo; }
  public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public LocalDate getStatementDate() { return statementDate; }
  public void setStatementDate(LocalDate statementDate) { this.statementDate = statementDate; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public Long getTotalChannelCount() { return totalChannelCount; }
  public void setTotalChannelCount(Long totalChannelCount) { this.totalChannelCount = totalChannelCount; }
  public Long getTotalLocalCount() { return totalLocalCount; }
  public void setTotalLocalCount(Long totalLocalCount) { this.totalLocalCount = totalLocalCount; }
  public Long getMatchedCount() { return matchedCount; }
  public void setMatchedCount(Long matchedCount) { this.matchedCount = matchedCount; }
  public Long getExceptionCount() { return exceptionCount; }
  public void setExceptionCount(Long exceptionCount) { this.exceptionCount = exceptionCount; }
  public LocalDateTime getStartedAt() { return startedAt; }
  public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
  public LocalDateTime getFinishedAt() { return finishedAt; }
  public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }
}
