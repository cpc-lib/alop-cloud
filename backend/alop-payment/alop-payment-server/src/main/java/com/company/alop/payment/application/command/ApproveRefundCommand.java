package com.company.alop.payment.application.command;

public record ApproveRefundCommand(
    long tenantId, String refundNo, long approverUserId, String workflowInstanceId, boolean approved, String comment) {
  public ApproveRefundCommand {
    if (tenantId <= 0 || refundNo == null || refundNo.isBlank() || approverUserId <= 0) {
      throw new IllegalArgumentException("approve refund command fields are required");
    }
  }
}
