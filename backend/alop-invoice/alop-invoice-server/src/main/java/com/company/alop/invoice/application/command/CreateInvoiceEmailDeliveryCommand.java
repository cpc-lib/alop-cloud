package com.company.alop.invoice.application.command;

import com.company.alop.invoice.domain.policy.EmailDeliveryPolicy;
import java.util.List;

/** Command to create an automatic or manual invoice email delivery instruction. */
public record CreateInvoiceEmailDeliveryCommand(
    long tenantId,
    long invoiceId,
    long applicationId,
    String source,
    Long parentInstructionId,
    String templateCode,
    List<EmailDeliveryPolicy.RecipientEntry> recipients,
    long requestedBy) {}
