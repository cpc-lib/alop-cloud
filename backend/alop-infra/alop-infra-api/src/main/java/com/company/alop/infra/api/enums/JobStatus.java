package com.company.alop.infra.api.enums;

/** Runtime state for scheduled infrastructure job metadata. */
public enum JobStatus {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
    DISABLED
}
