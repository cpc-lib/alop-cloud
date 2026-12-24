package com.company.alop.search.application.command;

/**
 * Application command to start a tenant-isolated versioned index rebuild job.
 */
public record StartReindexCommand(
    long tenantId,
    String docType,
    long targetGeneration,
    String operatorId) {

  public StartReindexCommand {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (targetGeneration < 0) {
      throw new IllegalArgumentException("targetGeneration must be non-negative");
    }
  }
}
