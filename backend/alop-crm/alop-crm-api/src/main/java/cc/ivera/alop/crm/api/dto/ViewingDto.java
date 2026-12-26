package cc.ivera.alop.crm.api.dto;

import cc.ivera.alop.crm.api.enums.ViewingStatus;
import java.time.Instant;

public record ViewingDto(
    long id,
    long tenantId,
    String viewingNo,
    long customerId,
    Long opportunityId,
    Instant appointmentTime,
    long advisorId,
    ViewingStatus status,
    String intentionLevel,
    String customerFeedback,
    Instant completedAt) {}
