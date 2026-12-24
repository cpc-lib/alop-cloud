package com.company.alop.search.application.command;

/**
 * Application command to upsert a versioned search document projection.
 */
public record UpsertSearchDocumentCommand(
    long tenantId,
    String docType,
    long docId,
    String title,
    String keywords,
    String status,
    String sourceEventId,
    long sourceVersion,
    boolean requireNewerVersion) {

  public UpsertSearchDocumentCommand {
    if (tenantId <= 0 || docId <= 0 || docType == null || docType.isBlank()) {
      throw new IllegalArgumentException("tenantId, docType, and docId are required");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
  }
}
