package com.company.alop.tenant.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tenant.api.dto.TenantAdmissionResponse;
import com.company.alop.tenant.api.dto.TenantDirectoryItem;
import com.company.alop.tenant.api.enums.TenantRouteStatus;
import com.company.alop.tenant.api.enums.TenantRouteType;
import com.company.alop.tenant.api.event.TenantEventType;
import com.company.alop.tenant.api.event.TenantLifecycleEventPayload;
import com.company.alop.tenant.api.event.TenantRouteChangedEventPayload;
import com.company.alop.tenant.application.assembler.TenantDirectoryAssembler;
import com.company.alop.tenant.application.assembler.TenantRouteAssembler;
import com.company.alop.tenant.application.query.GetTenantQuery;
import com.company.alop.tenant.application.query.TenantQueryService;
import com.company.alop.tenant.domain.event.TenantRouteChangedEvent;
import com.company.alop.tenant.domain.event.TenantSuspendedEvent;
import com.company.alop.tenant.domain.model.SupportSession;
import com.company.alop.tenant.domain.model.TenantId;
import com.company.alop.tenant.domain.route.TenantRoute;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.infrastructure.integration.TenantAuditIntegrationAdapter;
import com.company.alop.tenant.infrastructure.integration.TenantEventPublisherBridge;
import com.company.alop.tenant.infrastructure.mq.TenantEventRoutingKeys;
import com.company.alop.tenant.infrastructure.mq.TenantLifecycleMessageConverter;
import com.company.alop.tenant.infrastructure.persistence.converter.TenantEntityConverter;
import com.company.alop.tenant.infrastructure.persistence.entity.SupportSessionEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TenantConvertersAndMessagingTest {

    @Test
    void entityConverterRoundTripsTenantRouteAndSupportSession() {
        Map<String, Object> tenantRow = Map.of(
                "id", 7L,
                "tenant_create_request_id", "req-400001",
                "tenant_code", "delta",
                "tenant_name", "Delta Co",
                "tenant_type", "ENTERPRISE",
                "package_id", 2L,
                "timezone", "Asia/Shanghai",
                "currency", "CNY",
                "status", "ACTIVE",
                "version", 4L);
        Tenant tenant = TenantEntityConverter.toTenant(tenantRow);
        assertEquals(7L, tenant.id());
        assertEquals(TenantStatus.ACTIVE, tenant.status());
        assertEquals(4L, tenant.version());

        TenantAdmissionResponse admission = TenantEntityConverter.toAdmissionResponse(7L, "ACTIVE");
        assertTrue(admission.isAcceptsBusinessTraffic());
        assertFalse(TenantEntityConverter.toAdmissionResponse(7L, "SUSPENDED").isAcceptsBusinessTraffic());

        TenantDirectoryItem dirItem = TenantEntityConverter.toDirectoryItem(tenantRow);
        assertEquals("delta", dirItem.tenantCode());

        Map<String, Object> routeRow = Map.of(
                "route_type", "SHARED_SCHEMA",
                "datasource_key", "ds-1",
                "region", "cn-north",
                "status", "ACTIVE",
                "route_version", 2L);
        TenantRoute route = TenantEntityConverter.toTenantRoute(7L, routeRow);
        assertEquals(TenantRouteType.SHARED_SCHEMA, route.routeType());
        assertEquals(TenantRouteStatus.ACTIVE, route.status());
        assertEquals("ds-1", TenantRouteAssembler.toResolution(route).datasourceKey());

        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        SupportSession session = new SupportSession(11L, 88L, TenantId.of(7L), "Support",
                Set.of("tenant:read"), now, now.plusSeconds(300), SupportSession.Status.ACTIVE, now);
        SupportSessionEntity entity = TenantEntityConverter.toSupportSessionEntity(session);
        SupportSession restored = TenantEntityConverter.toSupportSession(entity);
        assertEquals(session.id(), restored.id());
        assertEquals(session.permissions(), restored.permissions());
    }

    @Test
    void eventBridgeAndMessageConverterRoundTripPayloads() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        TenantEventPublisherBridge bridge = new TenantEventPublisherBridge(mapper);
        TenantLifecycleMessageConverter converter = new TenantLifecycleMessageConverter(mapper);
        Instant now = Instant.parse("2026-12-23T05:00:00Z");

        TenantSuspendedEvent suspended = new TenantSuspendedEvent(
                "evt-10", 7L, "delta", "Overdue payment", 99L, 5L, now);
        String json = bridge.serialize(suspended);
        assertTrue(json.contains("TENANT_SUSPENDED"));

        TenantLifecycleEventPayload payload = (TenantLifecycleEventPayload) bridge.toWirePayload(suspended);
        byte[] bytes = converter.toBytes(payload);
        TenantLifecycleEventPayload decoded = converter.fromLifecycleBytes(bytes);
        assertEquals(payload, decoded);

        TenantRouteChangedEvent routeChanged = new TenantRouteChangedEvent(
                "evt-11", 7L, TenantRouteType.SHARED_SCHEMA, "ds-1",
                TenantRouteType.DEDICATED_DATASOURCE, "ds-2", "db_7", "cn-north",
                3L, "Scale up", 99L, now);
        TenantRouteChangedEventPayload routePayload =
                (TenantRouteChangedEventPayload) bridge.toWirePayload(routeChanged);
        assertEquals(routePayload, converter.fromRouteChangedBytes(converter.toBytes(routePayload)));

        assertEquals(TenantEventRoutingKeys.TENANT_ROUTE_CHANGED,
                TenantEventRoutingKeys.forEventType(TenantEventType.TENANT_ROUTE_CHANGED));
        assertThrows(IllegalArgumentException.class, () -> converter.fromLifecycleBytes(new byte[0]));

        TenantAuditIntegrationAdapter.AuditRecord audit = new TenantAuditIntegrationAdapter()
                .buildRecord("SuspendTenant", 7L, 99L, "Overdue", now, Map.of("ticket", "INC-1"));
        assertEquals("INC-1", audit.metadata().get("ticket"));
    }

    @Test
    void queryServiceEnforcesTenantIsolation() {
        Tenant tenantA = Tenant.rehydrate(1L, "req-400002", "alpha", "Alpha", "STANDARD", 1L,
                TenantStatus.ACTIVE, 1L);
        TenantQueryService queryService = new TenantQueryService(
                id -> id == 1L ? Optional.of(tenantA) : Optional.empty(),
                ids -> List.of());

        TenantDirectoryItem found = queryService.getTenant(new GetTenantQuery(1L, 1L)).orElseThrow();
        assertEquals(TenantDirectoryAssembler.toDirectoryItem(tenantA), found);

        assertThrows(BusinessException.class, () -> queryService.getTenant(new GetTenantQuery(1L, 2L)));
    }
}
