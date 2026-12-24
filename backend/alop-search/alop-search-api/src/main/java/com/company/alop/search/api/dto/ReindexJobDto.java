package com.company.alop.search.api.dto;

import java.time.Instant;

/**
 * Published status DTO for a versioned tenant search index rebuild job.
 */
public record ReindexJobDto(
    String jobId,
    long tenantId,
    String targetNamespace,
    String docType,
    String status,
    long processedCount,
    long rejectedStaleCount,
    String errorMessage,
    Instant startedAt,
    Instant completedAt) {}
