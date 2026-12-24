package com.company.alop.ap.domain.approval;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable approval decision record for a PaymentRequest.
 * Idempotency key: {@code (requestId, workflowDecisionId)}.
 */
public record PaymentRequestApproval(
    long id,
    long tenantId,
    long requestId,
    String workflowInstanceId,
    String workflowDecisionId,
    long approverId,
    ApprovalDecision decision,
    String comment,
    Instant decidedAt) {
  public PaymentRequestApproval {
    if (id <= 0 || tenantId <= 0 || requestId <= 0 || approverId <= 0
        || workflowInstanceId == null || workflowInstanceId.isBlank()
        || workflowDecisionId == null || workflowDecisionId.isBlank()
        || decision == null) {
      throw new IllegalArgumentException("approval decision fields are required");
    }
    Objects.requireNonNull(decidedAt, "decidedAt must not be null");
    workflowInstanceId = workflowInstanceId.trim();
    workflowDecisionId = workflowDecisionId.trim();
    comment = (comment == null || comment.isBlank()) ? null : comment.trim();
  }

  public String idempotencyKey() {
    return requestId + ":" + workflowDecisionId;
  }

  public boolean isApproved() {
    return decision == ApprovalDecision.APPROVED;
  }
}
