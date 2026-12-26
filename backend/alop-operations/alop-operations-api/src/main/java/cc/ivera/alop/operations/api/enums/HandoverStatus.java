package cc.ivera.alop.operations.api.enums;

/** HandoverOrder lifecycle states from operations STATE-MACHINE.md. */
public enum HandoverStatus {
  DRAFT,
  IN_PROGRESS,
  PENDING_CONFIRMATION,
  COMPLETED,
  CANCELLED
}
