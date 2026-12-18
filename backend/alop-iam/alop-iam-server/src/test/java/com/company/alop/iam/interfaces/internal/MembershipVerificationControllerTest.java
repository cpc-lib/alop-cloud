package com.company.alop.iam.interfaces.internal;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.api.dto.MembershipVerificationError;
import com.company.alop.iam.api.dto.MembershipVerificationResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.util.Set;
import java.util.Spliterators;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MembershipVerificationControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void validCallReturns200WithOnlyUserIdTenantIdAndMembershipId() throws Exception {
        MembershipVerificationController controller = new MembershipVerificationController((token, tenantId) -> {
            assertEquals("signed", token);
            assertEquals(100L, tenantId);
            return new TenantContext(100L, 1001L, 42L);
        });

        ResponseEntity<?> response = controller.verify("Bearer signed", "100");
        assertEquals(HttpStatus.OK, response.getStatusCode());
        MembershipVerificationResponse body = assertInstanceOf(MembershipVerificationResponse.class, response.getBody());
        assertEquals(42L, body.getUserId());
        assertEquals(100L, body.getTenantId());
        assertEquals(1001L, body.getMembershipId());

        var json = JSON.valueToTree(body);
        var fields = StreamSupport.stream(
                Spliterators.spliteratorUnknownSize(json.fieldNames(), 0), false).toList();
        assertEquals(Set.of("userId", "tenantId", "membershipId"), Set.copyOf(fields));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"Basic signed", "Bearer", "Bearer   ", "Bearer a b", "Bearer a\u0000b"})
    void missingOrMalformedAuthorizationReturns401WithoutCallingService(String authHeader) {
        AtomicInteger calls = new AtomicInteger();
        MembershipVerificationController controller = new MembershipVerificationController((t, id) -> {
            calls.incrementAndGet();
            return new TenantContext(id, 1L, 1L);
        });

        ResponseEntity<?> response = controller.verify(authHeader, "100");
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        MembershipVerificationError error = assertInstanceOf(MembershipVerificationError.class, response.getBody());
        assertEquals("TENANT_CONTEXT_REQUIRED", error.getCode());
        assertEquals(0, calls.get());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "0", "-1", "abc", "00100", "99999999999999999999999"})
    void missingOrInvalidSelectedTenantHeaderReturns401WithoutCallingService(String tenantHeader) {
        AtomicInteger calls = new AtomicInteger();
        MembershipVerificationController controller = new MembershipVerificationController((t, id) -> {
            calls.incrementAndGet();
            return new TenantContext(id, 1L, 1L);
        });

        ResponseEntity<?> response = controller.verify("Bearer signed", tenantHeader);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("TENANT_CONTEXT_REQUIRED",
                assertInstanceOf(MembershipVerificationError.class, response.getBody()).getCode());
        assertEquals(0, calls.get());
    }

    @Test
    void maps401And403And503WithoutLeakingTokenOrSql() {
        MembershipVerificationController denied = new MembershipVerificationController((t, id) -> {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        });
        ResponseEntity<?> forbidden = denied.verify("Bearer secret-jwt", "200");
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());
        MembershipVerificationError forbiddenErr = assertInstanceOf(MembershipVerificationError.class, forbidden.getBody());
        assertEquals("TENANT_ACCESS_DENIED", forbiddenErr.getCode());
        assertFalse(forbiddenErr.toString().contains("secret-jwt"));

        MembershipVerificationController badJwt = new MembershipVerificationController((t, id) -> {
            throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
        });
        ResponseEntity<?> unauthorized = badJwt.verify("Bearer secret-jwt", "100");
        assertEquals(HttpStatus.UNAUTHORIZED, unauthorized.getStatusCode());
        assertEquals("TENANT_CONTEXT_REQUIRED",
                assertInstanceOf(MembershipVerificationError.class, unauthorized.getBody()).getCode());

        MembershipVerificationController sqlDown = new MembershipVerificationController((t, id) -> {
            throw new SQLException("SELECT * FROM platform_user failed for secret-jwt");
        });
        ResponseEntity<?> unavailable = sqlDown.verify("Bearer secret-jwt", "100");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
        MembershipVerificationError sqlErr = assertInstanceOf(MembershipVerificationError.class, unavailable.getBody());
        assertEquals("IAM_UNAVAILABLE", sqlErr.getCode());
        assertFalse(sqlErr.toString().contains("secret-jwt"));
        assertFalse(sqlErr.toString().contains("platform_user"));

        // Oversized Bearer token (> 8192) rejected with 401 without calling service.
        AtomicInteger calls = new AtomicInteger();
        MembershipVerificationController oversized = new MembershipVerificationController((t, id) -> {
            calls.incrementAndGet();
            return new TenantContext(id, 1L, 1L);
        });
        String hugeToken = "a".repeat(8193);
        ResponseEntity<?> hugeResp = oversized.verify("Bearer " + hugeToken, "100");
        assertEquals(HttpStatus.UNAUTHORIZED, hugeResp.getStatusCode());
        assertEquals("TENANT_CONTEXT_REQUIRED",
                assertInstanceOf(MembershipVerificationError.class, hugeResp.getBody()).getCode());
        assertEquals(0, calls.get());

        // Unexpected RuntimeException mapped fail-closed to 503 IAM_UNAVAILABLE without leaking message.
        MembershipVerificationController runtimeFail = new MembershipVerificationController((t, id) -> {
            throw new IllegalStateException("internal-db-secret");
        });
        ResponseEntity<?> runtimeResp = runtimeFail.verify("Bearer secret-jwt", "100");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, runtimeResp.getStatusCode());
        MembershipVerificationError runtimeErr = assertInstanceOf(MembershipVerificationError.class, runtimeResp.getBody());
        assertEquals("IAM_UNAVAILABLE", runtimeErr.getCode());
        assertFalse(runtimeErr.toString().contains("internal-db-secret"));
        assertFalse(runtimeErr.toString().contains("secret-jwt"));
    }

    @Test
    void mockMvcExposesInternalMembershipVerifyPathWithoutRequestBody() throws Exception {
        MembershipVerificationController controller = new MembershipVerificationController(
                (token, tenantId) -> new TenantContext(tenantId, 1001L, 42L));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        var result = mockMvc.perform(MockMvcRequestBuilders.post("/internal/iam/v1/membership/verify")
                        .header("Authorization", "Bearer signed")
                        .header("X-Selected-Tenant-Id", "100"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andReturn();
        var body = JSON.readTree(result.getResponse().getContentAsString());
        assertEquals(42L, body.path("userId").asLong());
        assertEquals(100L, body.path("tenantId").asLong());
        assertEquals(1001L, body.path("membershipId").asLong());
    }
}
