-- Extension DDL: employee leave requests (hr_leave_request).
-- Strictly separates HR leave business data (alop_operations) from approval state (alop_workflow).
-- Links to workflow instance solely via workflow_instance_id and compact routing variables.

CREATE TABLE IF NOT EXISTS hr_leave_request (
    id                   BIGINT        NOT NULL PRIMARY KEY,
    tenant_id            BIGINT        NOT NULL,
    request_no           VARCHAR(64)   NOT NULL,
    applicant_user_id    BIGINT        NOT NULL,
    leave_type           VARCHAR(32)   NOT NULL,
    start_time           DATETIME(3)   NOT NULL,
    end_time             DATETIME(3)   NOT NULL,
    days                 DECIMAL(5,1)  NOT NULL,
    reason               VARCHAR(512)  NOT NULL,
    attachment_file_id   BIGINT        NULL,
    status               VARCHAR(32)   NOT NULL DEFAULT 'DRAFT',
    workflow_instance_id VARCHAR(128)  NULL,
    approver_id          BIGINT        NULL,
    approved_at          DATETIME(3)   NULL,
    reject_reason        VARCHAR(512)  NULL,
    version              INT           NOT NULL DEFAULT 0,
    created_at           DATETIME(3)   NOT NULL,
    updated_at           DATETIME(3)   NOT NULL,
    UNIQUE KEY uk_hr_leave_tenant_no (tenant_id, request_no),
    KEY idx_hr_leave_tenant_applicant (tenant_id, applicant_user_id, created_at),
    KEY idx_hr_leave_tenant_status (tenant_id, status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
