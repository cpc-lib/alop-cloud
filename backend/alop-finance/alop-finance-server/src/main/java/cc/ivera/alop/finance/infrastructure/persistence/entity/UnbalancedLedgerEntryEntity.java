package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

/** L5 double-entry ledger imbalance projection (SUM(DEBIT) != SUM(CREDIT)). */
public class UnbalancedLedgerEntryEntity {
  private Long entryId;
  private String entryNo;
  private LocalDate postingDate;
  private BigDecimal debitTotal;
  private BigDecimal creditTotal;

  public Long getEntryId() { return entryId; }
  public void setEntryId(Long entryId) { this.entryId = entryId; }
  public String getEntryNo() { return entryNo; }
  public void setEntryNo(String entryNo) { this.entryNo = entryNo; }
  public LocalDate getPostingDate() { return postingDate; }
  public void setPostingDate(LocalDate postingDate) { this.postingDate = postingDate; }
  public BigDecimal getDebitTotal() { return debitTotal; }
  public void setDebitTotal(BigDecimal debitTotal) { this.debitTotal = debitTotal; }
  public BigDecimal getCreditTotal() { return creditTotal; }
  public void setCreditTotal(BigDecimal creditTotal) { this.creditTotal = creditTotal; }
}
