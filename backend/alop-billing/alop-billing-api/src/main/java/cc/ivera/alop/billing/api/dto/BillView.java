package cc.ivera.alop.billing.api.dto;

import cc.ivera.alop.billing.api.enums.BillStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record BillView(
    long id,
    long tenantId,
    String billNo,
    long agreementId,
    long customerId,
    BigDecimal originalAmount,
    BigDecimal adjustmentAmount,
    BigDecimal payableAmount,
    LocalDate dueDate,
    BillStatus status,
    int version,
    List<BillItemView> items) {}
