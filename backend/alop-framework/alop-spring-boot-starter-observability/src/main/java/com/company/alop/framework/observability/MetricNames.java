package com.company.alop.framework.observability;

/**
 * Canonical ALOP Cloud metric name constants shared across services and dashboards.
 */
public final class MetricNames {

    public static final String HTTP_REQUESTS_TOTAL = "alop.http.requests.total";
    public static final String HTTP_REQUEST_DURATION = "alop.http.request.duration";
    public static final String OUTBOX_PENDING_COUNT = "alop.outbox.pending.count";
    public static final String OUTBOX_PUBLISHED_TOTAL = "alop.outbox.published.total";
    public static final String INBOX_DEDUP_HITS_TOTAL = "alop.inbox.dedup.hits.total";
    public static final String IDEMPOTENCY_CONFLICTS_TOTAL = "alop.idempotency.conflicts.total";
    public static final String JOB_EXECUTIONS_TOTAL = "alop.job.executions.total";
    public static final String JOB_OVERLAP_SKIPPED_TOTAL = "alop.job.overlap.skipped.total";
    public static final String LOCK_ACQUIRES_TOTAL = "alop.lock.acquires.total";
    public static final String INTEGRATION_UNKNOWN_TOTAL = "alop.integration.unknown.total";
    public static final String PAYMENT_CALLBACK_REJECTED_TOTAL = "alop.payment.callback.rejected.total";
    public static final String NOTIFICATION_CALLBACK_REJECTED_TOTAL = "alop.notification.callback.rejected.total";

    private MetricNames() {
    }
}
