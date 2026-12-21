package com.company.alop.tenant.interfaces.rest;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import com.company.alop.tenant.application.service.CreateTenantService;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantProvisioningRequestedPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantCreateIdempotencyRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantPackageRepository;
import com.company.alop.tenant.provisioning.TenantProvisioningFixture;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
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
import org.springframework.web.bind.annotation.PostMapping;

class TenantCreateV2ControllerTest {
    private TenantProvisioningFixture f;
    private CreateTenantService createTenantService;

    @BeforeEach
    void setup() throws Exception {
        f = new TenantProvisioningFixture();
        f.sql("DELETE FROM tenant");
        AtomicLong tenantIds = new AtomicLong(1000L);
        AtomicLong idempotencyIds = new AtomicLong(2000L);
        AtomicLong eventIds = new AtomicLong(3000L);
        createTenantService = new CreateTenantService(
                f.mysqlCompatibleDataSource(),
                f.tenantRepository,
                new JdbcTenantPackageRepository(f.mysqlCompatibleDataSource()),
                new JdbcTenantCreateIdempotencyRepository(f.mysqlCompatibleDataSource()),
                tenantIds::incrementAndGet,
                idempotencyIds::incrementAndGet,
                new JdbcTenantProvisioningRequestedPublisher(f.outboxStore, eventIds::incrementAndGet, f.provider));
    }

    @AfterEach
    void close() throws Exception {
        f.close();
    }

    @Test
    void authorizedRequestReturns202CreatingAndNeverUsesPlatformActorAsAdminUserId() throws Exception {
        PlatformAuthorizationPort allow = (auth, perm) -> {
            assertEquals("Bearer operator-jwt", auth);
            assertEquals("platform:tenant:create", perm);
            return new PlatformActor(9999L);
        };
        TenantCreateV2Controller controller = new TenantCreateV2Controller(allow, createTenantService);

        ResponseEntity<?> response = controller.create("idem-v2-001", "Bearer operator-jwt",
                validRequest("request-v2-001", "acme-v2", 7L, "Asia/Tokyo", "USD"));

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        CreateTenantAcceptedResponse body = assertInstanceOf(CreateTenantAcceptedResponse.class, response.getBody());
        assertTrue(body.tenantId() > 0);
        assertEquals("request-v2-001", body.tenantCreateRequestId());
        assertEquals("CREATING", body.status());
        assertEquals(0L, body.version());

        assertEquals(1, f.count("tenant"));
        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=" + body.tenantId()));
        assertEquals("Asia/Tokyo", f.value("SELECT timezone FROM tenant WHERE id=" + body.tenantId()));
        assertEquals("USD", f.value("SELECT currency FROM tenant WHERE id=" + body.tenantId()));

        assertEquals(1, f.count("mq_outbox"));
        ObjectNode outbox = f.outboxPayload();
        assertEquals("tenant.provisioning.requested.v1", outbox.path("eventType").asText());
        assertEquals(7L, outbox.path("data").path("adminUserId").asLong());
        assertNotEquals(9999L, outbox.path("data").path("adminUserId").asLong());
    }

    @Test
    void sameIdempotencyKeyAndRequestReplaysIdentical202WithoutDuplicates() throws Exception {
        TenantCreateV2Controller controller = new TenantCreateV2Controller(
                (auth, perm) -> new PlatformActor(9999L), createTenantService);
        CreateTenantRequestV2 request = validRequest("request-v2-002", "acme-replay", 7L, "Asia/Shanghai", "CNY");

        ResponseEntity<?> first = controller.create("idem-v2-002", "Bearer operator-jwt", request);
        ResponseEntity<?> replay = controller.create("idem-v2-002", "Bearer operator-jwt", request);

        assertEquals(HttpStatus.ACCEPTED, first.getStatusCode());
        assertEquals(HttpStatus.ACCEPTED, replay.getStatusCode());
        assertEquals(first.getBody(), replay.getBody());
        assertEquals(1, f.count("tenant"));
        assertEquals(1, f.count("mq_outbox"));
    }

    @Test
    void sameIdempotencyKeyWithDifferentAdminUserIdReturns409IdempotencyConflict() throws Exception {
        TenantCreateV2Controller controller = new TenantCreateV2Controller(
                (auth, perm) -> new PlatformActor(9999L), createTenantService);

        ResponseEntity<?> first = controller.create("idem-v2-003", "Bearer operator-jwt",
                validRequest("request-v2-003", "acme-conflict", 7L, "Asia/Shanghai", "CNY"));
        ResponseEntity<?> conflict = controller.create("idem-v2-003", "Bearer operator-jwt",
                validRequest("request-v2-003", "acme-conflict", 8L, "Asia/Shanghai", "CNY"));

        assertEquals(HttpStatus.ACCEPTED, first.getStatusCode());
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        TenantCreateError error = assertInstanceOf(TenantCreateError.class, conflict.getBody());
        assertEquals("IDEMPOTENCY_KEY_CONFLICT", error.code());
        assertEquals(1, f.count("tenant"));
        assertEquals(1, f.count("mq_outbox"));
    }

    @Test
    void invalidRequestFieldsOrLocaleReturn400BeforeAuthorizationOrTenantWrite() throws Exception {
        AtomicInteger authCalls = new AtomicInteger();
        TenantCreateV2Controller controller = new TenantCreateV2Controller((auth, perm) -> {
            authCalls.incrementAndGet();
            return new PlatformActor(9999L);
        }, createTenantService);

        assertBadRequest(controller.create("short", "Bearer jwt",
                validRequest("request-v2-004", "acme-1", 7L, "Asia/Shanghai", "CNY")));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt", null));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt",
                validRequest("short", "acme-1", 7L, "Asia/Shanghai", "CNY")));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt",
                validRequest("request-v2-004", "acme-1", null, "Asia/Shanghai", "CNY")));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt",
                validRequest("request-v2-004", "acme-1", 0L, "Asia/Shanghai", "CNY")));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt",
                validRequest("request-v2-004", "acme-1", 7L, "Mars/Olympus", "CNY")));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt",
                validRequest("request-v2-004", "acme-1", 7L, "Asia/Shanghai", "US")));
        assertBadRequest(controller.create("idem-v2-004", "Bearer jwt",
                validRequest("request-v2-004", "acme-1", 7L, " ", "CNY")));

        assertEquals(0, authCalls.get());
        assertEquals(0, f.count("tenant"));
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void iamDenialReturns403BeforeAnyTenantWrite() throws Exception {
        TenantCreateV2Controller controller = new TenantCreateV2Controller((auth, perm) -> {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }, createTenantService);

        ResponseEntity<?> response = controller.create("idem-v2-005", "Bearer denied",
                validRequest("request-v2-005", "acme-denied", 7L, "Asia/Shanghai", "CNY"));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        TenantCreateError error = assertInstanceOf(TenantCreateError.class, response.getBody());
        assertEquals("TENANT_ACCESS_DENIED", error.code());
        assertEquals(0, f.count("tenant"));
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void iamTransportFailureReturns503BeforeAnyTenantWrite() throws Exception {
        TenantCreateV2Controller controller = new TenantCreateV2Controller((auth, perm) -> {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }, createTenantService);

        ResponseEntity<?> response = controller.create("idem-v2-006", "Bearer operator-jwt",
                validRequest("request-v2-006", "acme-unavailable", 7L, "Asia/Shanghai", "CNY"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        TenantCreateError error = assertInstanceOf(TenantCreateError.class, response.getBody());
        assertEquals("TENANT_CREATE_NOT_READY", error.code());
        assertTrue(error.retryable());
        assertEquals(0, f.count("tenant"));
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void sqlInfrastructureFailureReturns503WithoutLeakingSqlDetails() {
        DataSource broken = (DataSource) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {DataSource.class}, (proxy, method, args) -> {
                    throw new SQLException("SELECT * FROM secret_table failed");
                });
        CreateTenantService brokenService = new CreateTenantService(broken, f.tenantRepository,
                new JdbcTenantPackageRepository(f.mysqlCompatibleDataSource()),
                new JdbcTenantCreateIdempotencyRepository(f.mysqlCompatibleDataSource()),
                () -> 1L, () -> 2L, (c, t, cmd) -> { });
        TenantCreateV2Controller controller = new TenantCreateV2Controller(
                (auth, perm) -> new PlatformActor(9999L), brokenService);

        ResponseEntity<?> response = controller.create("idem-v2-007", "Bearer operator-jwt",
                validRequest("request-v2-007", "acme-sql-fail", 7L, "Asia/Shanghai", "CNY"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        TenantCreateError error = assertInstanceOf(TenantCreateError.class, response.getBody());
        assertEquals("TENANT_CREATE_NOT_READY", error.code());
        assertFalse(error.message().contains("secret_table"));
    }

    @Test
    void missingPackageAndDuplicateTenantCodeMapToStableErrors() throws Exception {
        TenantCreateV2Controller controller = new TenantCreateV2Controller(
                (auth, perm) -> new PlatformActor(9999L), createTenantService);

        ResponseEntity<?> missingPackage = controller.create("idem-v2-008", "Bearer operator-jwt",
                new CreateTenantRequestV2("acme-missing-pkg", "Acme", "ENTERPRISE",
                        "unknown-pkg", 7L, "request-v2-008", "Asia/Shanghai", "CNY"));
        assertEquals(HttpStatus.NOT_FOUND, missingPackage.getStatusCode());
        assertEquals("TENANT_PACKAGE_NOT_FOUND",
                assertInstanceOf(TenantCreateError.class, missingPackage.getBody()).code());

        ResponseEntity<?> first = controller.create("idem-v2-009a", "Bearer operator-jwt",
                validRequest("request-v2-009a", "acme-dup", 7L, "Asia/Shanghai", "CNY"));
        assertEquals(HttpStatus.ACCEPTED, first.getStatusCode());
        ResponseEntity<?> duplicate = controller.create("idem-v2-009b", "Bearer operator-jwt",
                validRequest("request-v2-009b", "acme-dup", 7L, "Asia/Shanghai", "CNY"));
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatusCode());
        assertEquals("TENANT_CREATE_REQUEST_CONFLICT",
                assertInstanceOf(TenantCreateError.class, duplicate.getBody()).code());

        ResponseEntity<TenantCreateError> unreadable = controller.handleUnreadableBody();
        assertEquals(HttpStatus.BAD_REQUEST, unreadable.getStatusCode());
        assertEquals("TENANT_INVALID_REQUEST", unreadable.getBody().code());
    }

    @Test
    void unexpectedPostValidationRuntimeFailureReturnsSafe503WithoutLeakingDetails() {
        TenantCreateV2Controller controller = new TenantCreateV2Controller((auth, perm) -> {
            throw new IllegalStateException("clock moved backwards: secret-internal-detail");
        }, createTenantService);

        ResponseEntity<?> response = controller.create("idem-v2-010", "Bearer operator-jwt",
                validRequest("request-v2-010", "acme-runtime-fail", 7L, "Asia/Shanghai", "CNY"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        TenantCreateError error = assertInstanceOf(TenantCreateError.class, response.getBody());
        assertEquals("TENANT_CREATE_NOT_READY", error.code());
        assertFalse(error.message().contains("secret-internal-detail"));
        assertFalse(error.message().contains("clock"));
    }

    @Test
    void mockMvcDispatchesHttp202AndMapsMalformedJsonTo400() throws Exception {
        TenantCreateV2Controller controller = new TenantCreateV2Controller(
                (auth, perm) -> new PlatformActor(9999L), createTenantService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        String body = """
                {
                  "tenantCode": "acme-mvc",
                  "tenantName": "Acme MVC",
                  "tenantType": "ENTERPRISE",
                  "packageCode": "standard",
                  "adminUserId": 7,
                  "tenantCreateRequestId": "request-mvc-001",
                  "timezone": "Asia/Tokyo",
                  "currency": "USD"
                }
                """;
        var acceptedResult = mockMvc.perform(MockMvcRequestBuilders.post("/api/platform/v2/tenants")
                        .header("Idempotency-Key", "idem-mvc-001")
                        .header("Authorization", "Bearer operator-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(MockMvcResultMatchers.status().isAccepted())
                .andReturn();
        var acceptedJson = f.json.readTree(acceptedResult.getResponse().getContentAsString());
        assertTrue(acceptedJson.path("tenantId").asLong() > 0);
        assertEquals("request-mvc-001", acceptedJson.path("tenantCreateRequestId").asText());
        assertEquals("CREATING", acceptedJson.path("status").asText());
        assertEquals(0L, acceptedJson.path("version").asLong());

        var badResult = mockMvc.perform(MockMvcRequestBuilders.post("/api/platform/v2/tenants")
                        .header("Idempotency-Key", "idem-mvc-002")
                        .header("Authorization", "Bearer operator-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{malformed-json"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andReturn();
        var badJson = f.json.readTree(badResult.getResponse().getContentAsString());
        assertEquals("TENANT_INVALID_REQUEST", badJson.path("code").asText());
    }

    @Test
    void postMappingTargetsV2TenantsPath() throws Exception {
        Method create = TenantCreateV2Controller.class.getMethod("create",
                String.class, String.class, CreateTenantRequestV2.class);
        PostMapping mapping = create.getAnnotation(PostMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[] {"/api/platform/v2/tenants"}, mapping.value());
    }

    private static void assertBadRequest(ResponseEntity<?> response) {
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        TenantCreateError error = assertInstanceOf(TenantCreateError.class, response.getBody());
        assertEquals("TENANT_INVALID_REQUEST", error.code());
    }

    private static CreateTenantRequestV2 validRequest(String requestId, String tenantCode,
            Long adminUserId, String timezone, String currency) {
        return new CreateTenantRequestV2(tenantCode, "Acme " + tenantCode, "ENTERPRISE",
                "standard", adminUserId, requestId, timezone, currency);
    }
}
