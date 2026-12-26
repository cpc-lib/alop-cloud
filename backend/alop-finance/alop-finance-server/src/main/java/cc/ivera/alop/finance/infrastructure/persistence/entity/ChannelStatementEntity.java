package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.time.LocalDate;

/** Strongly-typed MyBatis persistence entity for {@code channel_statement}. */
public class ChannelStatementEntity {
  private Long id;
  private Long tenantId;
  private String channel;
  private LocalDate statementDate;
  private Long fileId;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getTenantId() { return tenantId; }
  public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
  public String getChannel() { return channel; }
  public void setChannel(String channel) { this.channel = channel; }
  public LocalDate getStatementDate() { return statementDate; }
  public void setStatementDate(LocalDate statementDate) { this.statementDate = statementDate; }
  public Long getFileId() { return fileId; }
  public void setFileId(Long fileId) { this.fileId = fileId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
