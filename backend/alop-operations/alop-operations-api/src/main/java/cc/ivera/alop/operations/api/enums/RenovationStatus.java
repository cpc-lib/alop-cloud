package cc.ivera.alop.operations.api.enums;

/** RenovationOrder lifecycle states from operations STATE-MACHINE.md. */
public enum RenovationStatus {
  DRAFT,
  PENDING_APPROVAL,
  APPROVED,
  IN_PROGRESS,
  COMPLETED,
  CANCELLED
}
