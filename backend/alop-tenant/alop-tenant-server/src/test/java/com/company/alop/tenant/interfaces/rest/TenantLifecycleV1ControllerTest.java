package com.company.alop.tenant.interfaces.rest;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import com.company.alop.tenant.application.service.TenantLifecycleService;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantLifecycleEventPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantLifecycleRepository;
import com.company.alop.tenant.infrastructure.security.FailClosedTenantTerminationReadinessChecker;
import com.company.alop.tenant.provisioning.TenantProvisioningFixture;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TenantLifecycleV1ControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private TenantProvisioningFixture f;
    private TenantLifecycleService lifecycleService;

    @BeforeEach
    void setup() throws Exception {
        f = new TenantProvisioningFixture();
        f.sql("UPDATE tenant SET status='ACTIVE', version=1 WHERE id=42");
        lifecycleService = new TenantLifecycleService(
                f.mysqlCompatibleDataSource(),
                new JdbcTenantLifecycleRepository(f.mysqlCompatibleDataSource()),
                new JdbcTenantLifecycleEventPublisher(f.outboxStore, new AtomicLong(8000L)::incrementAndGet, f.provider),
                new FailClosedTenantTerminationReadinessChecker());
    }

    @AfterEach
    void close() throws Exception {
        f.close();
    }

    @Test
    void frozenV1EndpointsSuspendResumeAndTerminateWithApiResponseEnvelope() throws Exception {
        PlatformAuthorizationPort allow = (auth, perm) -> {
            assertEquals("Bearer op-jwt", auth);
            assertEquals("platform:tenant:suspend", perm);
            return new PlatformActor(7001L);
        };
        TenantLifecycleV1Controller controller = new TenantLifecycleV1Controller(allow, lifecycleService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        var susp = mockMvc.perform(MockMvcRequestBuilders.post("/api/platform/v1/tenants/42/suspend")
                        .header("Authorization", "Bearer op-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Audit hold\"}"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andReturn();
        JsonNode suspJson = JSON.readTree(susp.getResponse().getContentAsString());
        assertEquals("OK", suspJson.path("code").asText());
        assertEquals("success", suspJson.path("message").asText());
        assertFalse(suspJson.path("traceId").asText().isBlank());
        assertEquals(42L, suspJson.path("data").path("tenantId").asLong());
        assertEquals("SUSPENDED", suspJson.path("data").path("status").asText());
        assertEquals(2L, suspJson.path("data").path("version").asLong());

        var res = mockMvc.perform(MockMvcRequestBuilders.post("/api/platform/v1/tenants/42/resume")
                        .header("Authorization", "Bearer op-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Audit cleared\"}"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andReturn();
        assertEquals("ACTIVE", JSON.readTree(res.getResponse().getContentAsString()).path("data").path("status").asText());

        var term = mockMvc.perform(MockMvcRequestBuilders.post("/api/platform/v1/tenants/42/terminate")
                        .header("Authorization", "Bearer op-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Contract ended\"}"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andReturn();
        assertEquals("TERMINATING", JSON.readTree(term.getResponse().getContentAsString()).path("data").path("status").asText());
        assertEquals(3, f.count("mq_outbox"));
    }

    @Test
    void rejectsInvalidInputsAndMalformedJsonWith400BeforeCallingIam() throws Exception {
        AtomicInteger iamCalls = new AtomicInteger();
        TenantLifecycleV1Controller controller = new TenantLifecycleV1Controller((auth, perm) -> {
            iamCalls.incrementAndGet();
            return new PlatformActor(7001L);
        }, lifecycleService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        assertEquals(HttpStatus.BAD_REQUEST,
                controller.suspend(0L, "Bearer jwt", new ReasonRequest("ok")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
                controller.suspend(42L, "Bearer jwt", null).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
                controller.suspend(42L, "Bearer jwt", new ReasonRequest("   ")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
                controller.suspend(42L, "Bearer jwt", new ReasonRequest("x".repeat(513))).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,
                controller.suspend(42L, "Bearer jwt", new ReasonRequest("bad\u0007bell")).getStatusCode());

        var malformed = mockMvc.perform(MockMvcRequestBuilders.post("/api/platform/v1/tenants/42/suspend")
                        .header("Authorization", "Bearer secret-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken-json"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andReturn();
        JsonNode errJson = JSON.readTree(malformed.getResponse().getContentAsString());
        assertEquals("TENANT_INVALID_REQUEST", errJson.path("code").asText());
        assertFalse(errJson.path("traceId").asText().isBlank());
        assertFalse(malformed.getResponse().getContentAsString().contains("secret-jwt"));
        assertEquals(0, iamCalls.get());
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void mapsIamDenyOutageNotFoundAndStateConflictWithoutLeakingSecrets() {
        TenantLifecycleV1Controller deniedCtrl = new TenantLifecycleV1Controller((auth, perm) -> {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }, lifecycleService);
        ResponseEntity<TenantLifecycleApiResponse> denied = deniedCtrl.suspend(42L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        assertEquals("TENANT_ACCESS_DENIED", denied.getBody().code());
        assertFalse(denied.getBody().toString().contains("secret-jwt"));

        TenantLifecycleV1Controller iamOutageCtrl = new TenantLifecycleV1Controller((auth, perm) -> {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }, lifecycleService);
        ResponseEntity<TenantLifecycleApiResponse> outage = iamOutageCtrl.suspend(42L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, outage.getStatusCode());
        assertEquals(TenantLifecycleErrors.TENANT_UNAVAILABLE.code(), outage.getBody().code());

        TenantLifecycleV1Controller allowCtrl = new TenantLifecycleV1Controller(
                (auth, perm) -> new PlatformActor(7001L), lifecycleService);
        ResponseEntity<TenantLifecycleApiResponse> notFound = allowCtrl.suspend(9999L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        assertEquals("TENANT_NOT_FOUND", notFound.getBody().code());

        ResponseEntity<TenantLifecycleApiResponse> badState = allowCtrl.resume(42L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.CONFLICT, badState.getStatusCode());
        assertEquals("TENANT_INVALID_STATE", badState.getBody().code());
    }

    @Test
    void handlesPathTypeMismatchInvalidActorOptimisticConflictSqlAndUnexpectedRuntimeErrors() throws Exception {
        // 1. Path variable type mismatch (/tenants/abc/suspend & int64 overflow) via MockMvc -> 400 ApiResponse.
        AtomicInteger iamCalls = new AtomicInteger();
        TenantLifecycleV1Controller ctrl = new TenantLifecycleV1Controller((auth, perm) -> {
            iamCalls.incrementAndGet();
            return new PlatformActor(7001L);
        }, lifecycleService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(ctrl).build();
        for (String badPath : new String[] {
                "/api/platform/v1/tenants/abc/suspend",
                "/api/platform/v1/tenants/99999999999999999999999/suspend"
        }) {
            var res = mockMvc.perform(MockMvcRequestBuilders.post(badPath)
                            .header("Authorization", "Bearer secret-jwt")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reason\":\"ok\"}"))
                    .andExpect(MockMvcResultMatchers.status().isBadRequest())
                    .andReturn();
            JsonNode json = JSON.readTree(res.getResponse().getContentAsString());
            assertEquals("TENANT_INVALID_REQUEST", json.path("code").asText());
            assertFalse(json.path("traceId").asText().isBlank());
            assertFalse(res.getResponse().getContentAsString().contains("secret-jwt"));
        }
        assertEquals(0, iamCalls.get());

        // 2. Null actor from authorization port -> 403 TENANT_ACCESS_DENIED.
        TenantLifecycleV1Controller nullActorCtrl = new TenantLifecycleV1Controller((auth, perm) -> null, lifecycleService);
        ResponseEntity<TenantLifecycleApiResponse> nullActorResp =
                nullActorCtrl.suspend(42L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.FORBIDDEN, nullActorResp.getStatusCode());
        assertEquals("TENANT_ACCESS_DENIED", nullActorResp.getBody().code());

        // 3. OPTIMISTIC_LOCK_CONFLICT -> 409, SQLException / unexpected RuntimeException -> 503 without leak.
        TenantLifecycleV1Controller conflictCtrl = new TenantLifecycleV1Controller((auth, perm) -> {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }, lifecycleService);
        assertEquals(HttpStatus.CONFLICT,
                conflictCtrl.suspend(42L, "Bearer secret-jwt", new ReasonRequest("ok")).getStatusCode());

        TenantLifecycleV1Controller runtimeCtrl = new TenantLifecycleV1Controller((auth, perm) -> {
            throw new IllegalStateException("jdbc-password-secret");
        }, lifecycleService);
        ResponseEntity<TenantLifecycleApiResponse> rtResp =
                runtimeCtrl.suspend(42L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, rtResp.getStatusCode());
        assertEquals("TENANT_UNAVAILABLE", rtResp.getBody().code());
        assertFalse(rtResp.getBody().toString().contains("jdbc-password-secret"));
        assertFalse(rtResp.getBody().toString().contains("secret-jwt"));

        javax.sql.DataSource brokenDataSource = new org.springframework.jdbc.datasource.AbstractDataSource() {
            @Override
            public java.sql.Connection getConnection() throws java.sql.SQLException {
                throw new java.sql.SQLException("SELECT secret_table failed");
            }

            @Override
            public java.sql.Connection getConnection(String username, String password) throws java.sql.SQLException {
                throw new java.sql.SQLException("SELECT secret_table failed");
            }
        };
        TenantLifecycleService sqlFailingService = new TenantLifecycleService(
                brokenDataSource,
                new JdbcTenantLifecycleRepository(f.mysqlCompatibleDataSource()),
                new JdbcTenantLifecycleEventPublisher(f.outboxStore, new AtomicLong(8500L)::incrementAndGet, f.provider),
                new FailClosedTenantTerminationReadinessChecker());
        TenantLifecycleV1Controller sqlCtrl = new TenantLifecycleV1Controller(
                (auth, perm) -> new PlatformActor(7001L), sqlFailingService);
        ResponseEntity<TenantLifecycleApiResponse> sqlResp =
                sqlCtrl.suspend(42L, "Bearer secret-jwt", new ReasonRequest("ok"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, sqlResp.getStatusCode());
        assertEquals("TENANT_UNAVAILABLE", sqlResp.getBody().code());
        assertFalse(sqlResp.getBody().toString().contains("secret_table"));
    }
}
