package com.company.alop.search.api.dto;

/**
 * Published read-model DTO for a projected search document.
 */
public record SearchDocumentDto(
    long tenantId,
    String docType,
    long docId,
    String title,
    String keywords,
    String status,
    String sourceEventId,
    long sourceVersion) {

  public SearchDocumentDto {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (docId <= 0) {
      throw new IllegalArgumentException("docId must be positive");
    }
    if (docType == null || docType.isBlank()) {
      throw new IllegalArgumentException("docType must not be blank");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
  }
}
