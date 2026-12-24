package com.company.alop.tenant.infrastructure.persistence.converter;

import com.company.alop.tenant.api.dto.TenantAdmissionResponse;
import com.company.alop.tenant.api.dto.TenantDirectoryItem;
import com.company.alop.tenant.api.enums.TenantRouteStatus;
import com.company.alop.tenant.api.enums.TenantRouteType;
import com.company.alop.tenant.domain.model.SupportSession;
import com.company.alop.tenant.domain.model.TenantId;
import com.company.alop.tenant.domain.route.TenantRoute;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.infrastructure.persistence.entity.SupportSessionEntity;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Converters translating between MyBatis row maps/entities and domain models. */
public final class TenantEntityConverter {
    private TenantEntityConverter() {
    }

    public static Tenant toTenant(Map<String, Object> row) {
        Objects.requireNonNull(row, "row");
        long id = requireLong(row, "id");
        String requestId = requireString(row, "tenant_create_request_id");
        String code = requireString(row, "tenant_code");
        String name = requireString(row, "tenant_name");
        String type = requireString(row, "tenant_type");
        Long packageId = optionalLong(row, "package_id");
        String timezone = optionalString(row, "timezone");
        String currency = optionalString(row, "currency");
        TenantStatus status = TenantStatus.valueOf(requireString(row, "status"));
        long version = requireLong(row, "version");
        return Tenant.rehydrate(id, requestId, code, name, type, packageId, timezone, currency, status, version);
    }

    public static TenantRoute toTenantRoute(long tenantId, Map<String, Object> row) {
        Objects.requireNonNull(row, "row");
        TenantRouteType routeType = TenantRouteType.valueOf(requireString(row, "route_type"));
        String datasourceKey = requireString(row, "datasource_key");
        String schemaName = optionalString(row, "schema_name");
        String region = optionalString(row, "region");
        String storageNamespace = optionalString(row, "storage_namespace");
        String searchNamespace = optionalString(row, "search_namespace");
        TenantRouteStatus status = TenantRouteStatus.valueOf(requireString(row, "status"));
        long routeVersion = row.get("route_version") == null ? 0L : requireLong(row, "route_version");
        return new TenantRoute(TenantId.of(tenantId), routeType, datasourceKey, schemaName,
                region, storageNamespace, searchNamespace, status, routeVersion);
    }

    public static SupportSession toSupportSession(SupportSessionEntity entity) {
        Objects.requireNonNull(entity, "entity");
        Set<String> perms = parsePermissions(entity.getPermissionsJson());
        return new SupportSession(
                entity.getId(),
                entity.getPlatformUserId(),
                TenantId.of(entity.getTenantId()),
                entity.getReason(),
                perms,
                entity.getStartTime().toInstant(),
                entity.getExpireTime().toInstant(),
                SupportSession.Status.valueOf(entity.getStatus()),
                entity.getCreatedAt().toInstant());
    }

    public static SupportSessionEntity toSupportSessionEntity(SupportSession session) {
        Objects.requireNonNull(session, "session");
        SupportSessionEntity entity = new SupportSessionEntity();
        entity.setId(session.id());
        entity.setPlatformUserId(session.platformUserId());
        entity.setTenantId(session.tenantId().value());
        entity.setReason(session.reason());
        entity.setPermissionsJson(formatPermissions(session.permissions()));
        entity.setStartTime(Timestamp.from(session.startTime()));
        entity.setExpireTime(Timestamp.from(session.expireTime()));
        entity.setStatus(session.status().name());
        entity.setCreatedAt(Timestamp.from(session.createdAt()));
        return entity;
    }

    public static TenantDirectoryItem toDirectoryItem(Map<String, Object> row) {
        Objects.requireNonNull(row, "row");
        return new TenantDirectoryItem(
                requireLong(row, "id"),
                requireString(row, "tenant_code"),
                requireString(row, "tenant_name"),
                requireString(row, "status"));
    }

    public static TenantAdmissionResponse toAdmissionResponse(long tenantId, String status) {
        TenantStatus tenantStatus = TenantStatus.valueOf(Objects.requireNonNull(status, "status"));
        return new TenantAdmissionResponse(tenantId, tenantStatus.name(), tenantStatus == TenantStatus.ACTIVE);
    }

    private static Set<String> parsePermissions(String json) {
        if (json == null || json.isBlank()) {
            return Set.of();
        }
        String stripped = json.trim();
        if (stripped.startsWith("[") && stripped.endsWith("]")) {
            stripped = stripped.substring(1, stripped.length() - 1).trim();
        }
        if (stripped.isEmpty()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        Arrays.stream(stripped.split(","))
                .map(s -> s.trim().replaceAll("^\"|\"$", ""))
                .filter(s -> !s.isEmpty())
                .forEach(result::add);
        return Set.copyOf(result);
    }

    private static String formatPermissions(Set<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (String perm : permissions) {
            if (!first) {
                sb.append(',');
            }
            sb.append('"').append(perm).append('"');
            first = false;
        }
        sb.append(']');
        return sb.toString();
    }

    private static long requireLong(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value instanceof Number num) {
            return num.longValue();
        }
        throw new IllegalArgumentException("Missing or non-numeric column: " + key);
    }

    private static Long optionalLong(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number num) {
            return num.longValue();
        }
        throw new IllegalArgumentException("Non-numeric column: " + key);
    }

    private static String requireString(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("Missing column: " + key);
        }
        return value.toString();
    }

    private static String optionalString(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : value.toString();
    }
}
