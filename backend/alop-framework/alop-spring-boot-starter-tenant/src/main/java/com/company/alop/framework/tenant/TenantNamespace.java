package com.company.alop.framework.tenant;

import java.util.StringJoiner;

/**
 * Builds canonical tenant-prefixed namespaces for Redis, MQ, Elasticsearch, and MinIO.
 */
public final class TenantNamespace {

    private TenantNamespace() {
    }

    public static String redisKey(long tenantId, String... segments) {
        TenantGuard.requireValidTenantId(tenantId);
        return joinRequired("alop:t:" + tenantId, ":", segments);
    }

    public static String mqRoutingKey(long tenantId, String domain, String event) {
        TenantGuard.requireValidTenantId(tenantId);
        return "t." + tenantId + "." + requireSegment(domain, "domain") + "." + requireSegment(event, "event");
    }

    public static String esIndex(long tenantId, String indexName) {
        TenantGuard.requireValidTenantId(tenantId);
        return "alop-t-" + tenantId + "-" + requireSegment(indexName, "indexName");
    }

    public static String minioPrefix(long tenantId, String... segments) {
        TenantGuard.requireValidTenantId(tenantId);
        return joinRequired("tenant-" + tenantId, "/", segments);
    }

    private static String joinRequired(String prefix, String delimiter, String... segments) {
        if (segments == null || segments.length == 0) {
            throw new IllegalArgumentException("At least one namespace segment is required");
        }
        StringJoiner joiner = new StringJoiner(delimiter);
        joiner.add(prefix);
        for (int i = 0; i < segments.length; i++) {
            joiner.add(requireSegment(segments[i], "segment[" + i + "]"));
        }
        return joiner.toString();
    }

    private static String requireSegment(String segment, String label) {
        if (segment == null || segment.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return segment.trim();
    }
}
