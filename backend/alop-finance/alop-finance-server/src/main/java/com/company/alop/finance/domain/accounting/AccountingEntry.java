package com.company.alop.finance.domain.accounting;

import com.company.alop.finance.api.enums.AccountingDirection;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Double-entry accounting entry; posting requires balanced debit/credit totals. */
public class AccountingEntry {

  public enum Status { DRAFT, POSTED }

  public long id;
  public long tenantId;
  public String entryNo;
  public String businessType;
  public long businessId;
  public String postingType;
  public Instant occurredAt;
  public LocalDate postingDate;
  public Status status;
  public String description;
  public final List<AccountingLine> lines = new ArrayList<>();

  public static AccountingEntry createDraft(
      long id, long tenantId, String entryNo, String businessType, long businessId,
      String postingType, Instant occurredAt, LocalDate postingDate, String description) {
    if (id <= 0 || tenantId <= 0 || businessId <= 0 || postingDate == null || occurredAt == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (entryNo == null || entryNo.isBlank() || businessType == null || businessType.isBlank()
        || postingType == null || postingType.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    AccountingEntry e = new AccountingEntry();
    e.id = id; e.tenantId = tenantId; e.entryNo = entryNo.trim();
    e.businessType = businessType.trim().toUpperCase(); e.businessId = businessId;
    e.postingType = postingType.trim().toUpperCase(); e.occurredAt = occurredAt;
    e.postingDate = postingDate; e.status = Status.DRAFT; e.description = description;
    return e;
  }

  public void addLine(AccountingLine line) {
    if (status != Status.DRAFT) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (line == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    lines.add(line);
  }

  public void post() {
    if (status != Status.DRAFT) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (lines.size() < 2 || debitTotal().compareTo(creditTotal()) != 0) {
      throw new BusinessException(FinanceErrors.LEDGER_UNBALANCED);
    }
    status = Status.POSTED;
  }

  public BigDecimal debitTotal() {
    return lines.stream().filter(l -> l.direction() == AccountingDirection.DEBIT)
        .map(AccountingLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  public BigDecimal creditTotal() {
    return lines.stream().filter(l -> l.direction() == AccountingDirection.CREDIT)
        .map(AccountingLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
