package com.company.alop.search.api.enums;

/**
 * State machine states for tenant-isolated versioned search index rebuild jobs.
 */
public enum ReindexJobStatus {
  PENDING,
  RUNNING,
  SWITCHING,
  COMPLETED,
  FAILED,
  CANCELLED
}
