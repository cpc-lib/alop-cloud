package cc.ivera.alop.operations.domain.sla;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.operations.api.enums.WorkOrderPriority;
import cc.ivera.alop.operations.domain.model.OperationsErrors;
import java.time.Duration;

/** SLA budget per priority, expressed as response and resolution durations. */
public record SlaPolicy(String slaType, Duration responseTime, Duration resolutionTime) {

  public SlaPolicy {
    if (slaType == null || slaType.isBlank()
        || responseTime == null || resolutionTime == null
        || responseTime.isNegative() || resolutionTime.isNegative()) {
      throw new BusinessException(OperationsErrors.SLA_POLICY_INVALID);
    }
  }

  public static SlaPolicy defaultFor(WorkOrderPriority priority) {
    WorkOrderPriority p = priority == null ? WorkOrderPriority.MEDIUM : priority;
    return switch (p) {
      case URGENT -> new SlaPolicy("URGENT", Duration.ofMinutes(30), Duration.ofHours(4));
      case HIGH -> new SlaPolicy("HIGH", Duration.ofHours(1), Duration.ofHours(8));
      case MEDIUM -> new SlaPolicy("MEDIUM", Duration.ofHours(4), Duration.ofHours(24));
      case LOW -> new SlaPolicy("LOW", Duration.ofHours(8), Duration.ofHours(72));
    };
  }
}
