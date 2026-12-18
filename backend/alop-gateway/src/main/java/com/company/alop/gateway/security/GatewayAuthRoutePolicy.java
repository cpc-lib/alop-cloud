package com.company.alop.gateway.security;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Exact-match public route policy for Gateway admission.
 * Wildcards, query strings, percent-encoded characters, and relative segments are rejected.
 */
public final class GatewayAuthRoutePolicy {
    private final Set<String> exactPublicPaths;

    public GatewayAuthRoutePolicy(List<String> publicPaths) {
        Set<String> validated = new LinkedHashSet<>();
        if (publicPaths != null) {
            for (String path : publicPaths) {
                validatePath(path);
                validated.add(path);
            }
        }
        this.exactPublicPaths = Collections.unmodifiableSet(validated);
    }

    public boolean isPublic(String path) {
        return path != null && exactPublicPaths.contains(path);
    }

    private static void validatePath(String path) {
        if (path == null || path.isBlank() || !path.equals(path.trim())) {
            throw new IllegalArgumentException("Public route path must be non-blank without surrounding whitespace");
        }
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("Public route path must start with '/': " + path);
        }
        if (path.contains("*") || path.contains("?") || path.contains("#")
                || path.contains("%") || path.contains("\\") || path.contains("//")) {
            throw new IllegalArgumentException("Public route path must be an exact normalized path: " + path);
        }
        String[] segments = path.split("/", -1);
        for (int i = 1; i < segments.length; i++) {
            String segment = segments[i];
            if (".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("Public route path must not contain relative segments: " + path);
            }
        }
    }
}
