package com.company.alop.invoice.api.enums;

/** Invoice lifecycle states defined by the V7.0 invoice state machine. */
public enum InvoiceStatus {
    DRAFT,
    SUBMITTED,
    APPROVED,
    ISSUING,
    ISSUED,
    FAILED,
    UNKNOWN,
    RED_FLUSHING,
    RED_FLUSHED
}
