package com.company.alop.infra.application.query;

/** Query to list registered job metadata within a tenant scope. */
public record ListJobMetaQuery(long tenantId) {
}
