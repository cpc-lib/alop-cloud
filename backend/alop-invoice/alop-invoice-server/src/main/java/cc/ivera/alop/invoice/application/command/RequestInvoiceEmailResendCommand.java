package cc.ivera.alop.invoice.application.command;

import cc.ivera.alop.invoice.domain.policy.EmailDeliveryPolicy;
import java.util.List;

/** Command to manually resend an invoice email, creating an immutable new instruction. */
public record RequestInvoiceEmailResendCommand(
    long tenantId,
    long invoiceId,
    Long parentInstructionId,
    String templateCode,
    List<EmailDeliveryPolicy.RecipientEntry> recipients,
    long requestedBy) {}
