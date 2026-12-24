package com.company.alop.invoice.domain.delivery;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.time.Instant;

/** Delivery instruction aggregate kept separate from the immutable invoice tax fact. */
public final class DeliveryInstruction {
    private static final ErrorDefinition INVALID_STATE =
            new ErrorDefinition("INVOICE_DELIVERY_INVALID_STATE", 409, false,
                    "发票发送指令当前状态不允许该操作");

    private final long id;
    private final long tenantId;
    private final long invoiceId;
    private final Instant requestedAt;
    private DeliveryInstructionStatus status;

    private DeliveryInstruction(long id, long tenantId, long invoiceId, Instant requestedAt) {
        if (id <= 0 || tenantId <= 0 || invoiceId <= 0) {
            throw new IllegalArgumentException("id, tenantId and invoiceId must be positive");
        }
        if (requestedAt == null) {
            throw new IllegalArgumentException("requestedAt must not be null");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.invoiceId = invoiceId;
        this.requestedAt = requestedAt;
        this.status = DeliveryInstructionStatus.CREATED;
    }

    public static DeliveryInstruction created(long id, long tenantId, long invoiceId, Instant requestedAt) {
        return new DeliveryInstruction(id, tenantId, invoiceId, requestedAt);
    }

    public static DeliveryInstruction reconstitute(
            long id,
            long tenantId,
            long invoiceId,
            Instant requestedAt,
            DeliveryInstructionStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
        DeliveryInstruction instruction = new DeliveryInstruction(id, tenantId, invoiceId, requestedAt);
        instruction.status = status;
        return instruction;
    }

    public long id() {
        return id;
    }

    public long tenantId() {
        return tenantId;
    }

    public long invoiceId() {
        return invoiceId;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public DeliveryInstructionStatus status() {
        return status;
    }

    public void queue() {
        move(DeliveryInstructionStatus.CREATED, DeliveryInstructionStatus.QUEUED);
    }

    public void startSending() {
        move(DeliveryInstructionStatus.QUEUED, DeliveryInstructionStatus.SENDING);
    }

    public void sent() {
        move(DeliveryInstructionStatus.SENDING, DeliveryInstructionStatus.SENT);
    }

    public void partiallySent() {
        move(DeliveryInstructionStatus.SENDING, DeliveryInstructionStatus.PARTIALLY_SENT);
    }

    public void fail() {
        if (status != DeliveryInstructionStatus.CREATED
                && status != DeliveryInstructionStatus.QUEUED
                && status != DeliveryInstructionStatus.SENDING) {
            throw new BusinessException(INVALID_STATE);
        }
        status = DeliveryInstructionStatus.FAILED;
    }

    public void cancel() {
        if (status != DeliveryInstructionStatus.CREATED && status != DeliveryInstructionStatus.QUEUED) {
            throw new BusinessException(INVALID_STATE);
        }
        status = DeliveryInstructionStatus.CANCELLED;
    }

    private void move(DeliveryInstructionStatus expected, DeliveryInstructionStatus target) {
        if (status != expected) {
            throw new BusinessException(INVALID_STATE);
        }
        status = target;
    }
}
