package com.company.alop.tenant.interfaces.internal;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.tenant.api.dto.TenantAdmissionError;
import com.company.alop.tenant.api.dto.TenantAdmissionResponse;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Optional;
import java.util.Set;
import java.util.Spliterators;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TenantAdmissionControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void activeTenantReturns200WithExactThreeContractFields() throws Exception {
        TenantAdmissionController controller = new TenantAdmissionController(
                tenantId -> Optional.of(TenantStatus.ACTIVE));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        var result = mockMvc.perform(MockMvcRequestBuilders.post("/internal/tenant/v1/admission/verify")
                        .header("X-Selected-Tenant-Id", "100"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andReturn();
        var json = JSON.readTree(result.getResponse().getContentAsString());
        var fields = StreamSupport.stream(
                Spliterators.spliteratorUnknownSize(json.fieldNames(), 0), false).toList();
        assertEquals(Set.of("tenantId", "status", "acceptsBusinessTraffic"), Set.copyOf(fields));
        assertEquals(100L, json.get("tenantId").asLong());
        assertEquals("ACTIVE", json.get("status").asText());
        assertTrue(json.get("acceptsBusinessTraffic").asBoolean());
    }

    @ParameterizedTest
    @EnumSource(value = TenantStatus.class, names = {"CREATING", "SUSPENDED", "EXPIRED", "TERMINATING", "TERMINATED"})
    void nonActiveTenantStatusesReturn403TenantDisabled(TenantStatus nonActiveStatus) {
        TenantAdmissionController controller = new TenantAdmissionController(
                tenantId -> Optional.of(nonActiveStatus));
        ResponseEntity<?> response = controller.verify(headerWith("100"));
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("TENANT_DISABLED", assertInstanceOf(TenantAdmissionError.class, response.getBody()).getCode());
    }

    @Test
    void missingTenantReturns404AndDatabaseOrRuntimeFailureReturns503WithoutLeak() {
        TenantAdmissionController missingCtrl = new TenantAdmissionController(id -> Optional.empty());
        ResponseEntity<?> notFound = missingCtrl.verify(headerWith("100"));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        assertEquals("TENANT_NOT_FOUND", assertInstanceOf(TenantAdmissionError.class, notFound.getBody()).getCode());

        TenantAdmissionController sqlCtrl = new TenantAdmissionController(id -> {
            throw new SQLException("SELECT status FROM tenant failed on host db-prod");
        });
        ResponseEntity<?> sqlResp = sqlCtrl.verify(headerWith("100"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, sqlResp.getStatusCode());
        TenantAdmissionError sqlErr = assertInstanceOf(TenantAdmissionError.class, sqlResp.getBody());
        assertEquals("TENANT_UNAVAILABLE", sqlErr.getCode());
        assertFalse(sqlErr.toString().contains("db-prod"));

        TenantAdmissionController rtCtrl = new TenantAdmissionController(id -> {
            throw new IllegalStateException("internal-pool-secret");
        });
        ResponseEntity<?> rtResp = rtCtrl.verify(headerWith("100"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, rtResp.getStatusCode());
        TenantAdmissionError rtErr = assertInstanceOf(TenantAdmissionError.class, rtResp.getBody());
        assertEquals("TENANT_UNAVAILABLE", rtErr.getCode());
        assertFalse(rtErr.toString().contains("internal-pool-secret"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "0", "-1", "abc", "00100", "99999999999999999999999"})
    void malformedOrDuplicateTenantHeaderReturns400WithoutQueryingRepository(String badValue) {
        AtomicInteger calls = new AtomicInteger();
        TenantAdmissionController controller = new TenantAdmissionController(id -> {
            calls.incrementAndGet();
            return Optional.of(TenantStatus.ACTIVE);
        });

        ResponseEntity<?> bad = controller.verify(headerWith(badValue));
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());
        assertEquals("TENANT_INVALID_REQUEST", assertInstanceOf(TenantAdmissionError.class, bad.getBody()).getCode());

        ResponseEntity<?> missing = controller.verify(new HttpHeaders());
        assertEquals(HttpStatus.BAD_REQUEST, missing.getStatusCode());

        HttpHeaders duplicate = new HttpHeaders();
        duplicate.add("X-Selected-Tenant-Id", "100");
        duplicate.add("X-Selected-Tenant-Id", "200");
        ResponseEntity<?> dupResp = controller.verify(duplicate);
        assertEquals(HttpStatus.BAD_REQUEST, dupResp.getStatusCode());
        assertEquals(0, calls.get());
    }

    @Test
    void applicationYmlRequiresServerMtlsClientAuthWithoutHardcodedSecrets() throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertNotNull(stream);
            String yaml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(yaml.contains("client-auth: need"));
            assertTrue(yaml.contains("bundle: ${ALOP_TENANT_SERVER_SSL_BUNDLE:tenant-server}"));
        }
    }

    private static HttpHeaders headerWith(String tenantId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Selected-Tenant-Id", tenantId);
        return headers;
    }
}
