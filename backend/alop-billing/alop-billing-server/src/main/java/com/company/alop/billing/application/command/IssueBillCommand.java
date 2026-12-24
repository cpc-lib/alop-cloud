package com.company.alop.billing.application.command;

public record IssueBillCommand(
    long tenantId,
    long billId,
    int expectedVersion,
    String idempotencyKey) {
  public IssueBillCommand {
    if (tenantId <= 0 || billId <= 0 || expectedVersion < 0) {
      throw new IllegalArgumentException("Invalid IssueBillCommand");
    }
  }
}
