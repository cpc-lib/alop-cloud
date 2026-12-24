package com.company.alop.tenant.domain.model;

import java.util.Objects;
import java.util.regex.Pattern;

/** Value model representing {@code tenant_branding} configuration. */
public final class TenantBranding {
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private final TenantId tenantId;
    private final String displayName;
    private final String logoUrl;
    private final String primaryColor;
    private final String faviconUrl;
    private final String supportEmail;
    private final long version;

    public TenantBranding(TenantId tenantId, String displayName, String logoUrl,
            String primaryColor, String faviconUrl, String supportEmail, long version) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        this.displayName = requireBounded(displayName, "displayName", 128);
        this.logoUrl = optionalBounded(logoUrl, "logoUrl", 512);
        if (primaryColor != null && !primaryColor.isBlank() && !HEX_COLOR.matcher(primaryColor.trim()).matches()) {
            throw new IllegalArgumentException("primaryColor must be a 6-digit hex color like #1677FF");
        }
        this.primaryColor = normalizeOptional(primaryColor);
        this.faviconUrl = optionalBounded(faviconUrl, "faviconUrl", 512);
        if (supportEmail != null && !supportEmail.isBlank() && !supportEmail.contains("@")) {
            throw new IllegalArgumentException("supportEmail must be a valid email address");
        }
        this.supportEmail = normalizeOptional(supportEmail);
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.version = version;
    }

    public TenantBranding update(String displayName, String logoUrl, String primaryColor,
            String faviconUrl, String supportEmail) {
        return new TenantBranding(tenantId, displayName, logoUrl, primaryColor,
                faviconUrl, supportEmail, version + 1);
    }

    public TenantId tenantId() { return tenantId; }
    public String displayName() { return displayName; }
    public String logoUrl() { return logoUrl; }
    public String primaryColor() { return primaryColor; }
    public String faviconUrl() { return faviconUrl; }
    public String supportEmail() { return supportEmail; }
    public long version() { return version; }

    private static String requireBounded(String value, String label, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new IllegalArgumentException(label + " must be 1-" + max + " characters");
        }
        return value.trim();
    }

    private static String optionalBounded(String value, String label, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new IllegalArgumentException(label + " must be at most " + max + " characters");
        }
        return trimmed;
    }

    private static String normalizeOptional(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
