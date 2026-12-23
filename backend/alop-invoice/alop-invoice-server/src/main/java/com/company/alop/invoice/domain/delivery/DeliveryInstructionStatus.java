package com.company.alop.invoice.domain.delivery;

/** Independent invoice email delivery lifecycle. */
public enum DeliveryInstructionStatus {
    CREATED,
    QUEUED,
    SENDING,
    SENT,
    PARTIALLY_SENT,
    FAILED,
    CANCELLED
}
