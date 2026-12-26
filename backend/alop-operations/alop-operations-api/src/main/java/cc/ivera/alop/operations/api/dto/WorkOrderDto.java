package cc.ivera.alop.operations.api.dto;

import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.api.enums.WorkOrderStatus;
import cc.ivera.alop.operations.api.enums.WorkOrderType;
import java.time.Instant;

/** Published read model for an operation work order. */
public record WorkOrderDto(
    long id,
    long tenantId,
    String workOrderNo,
    WorkOrderType workOrderType,
    Long resourceUnitId,
    Long customerId,
    Long agreementId,
    String externalTicketId,
    WorkOrderPriority priority,
    WorkOrderStatus status,
    Long assigneeId,
    Instant slaDueAt,
    String description,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
