package com.company.alop.invoice.application.command;

import com.company.alop.invoice.domain.application.DeliveryMode;
import com.company.alop.invoice.domain.application.InvoiceApplicationItem;
import java.math.BigDecimal;
import java.util.List;

/** Command to create a new invoice application. */
public record CreateInvoiceApplicationCommand(
    long tenantId,
    String applicationNo,
    long customerId,
    String invoiceType,
    String title,
    BigDecimal requestedAmount,
    DeliveryMode deliveryMode,
    List<InvoiceApplicationItem> items,
    long operatorId) {}
