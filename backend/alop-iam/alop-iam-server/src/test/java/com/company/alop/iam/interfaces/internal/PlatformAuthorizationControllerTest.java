package com.company.alop.iam.interfaces.internal;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.api.dto.PlatformAuthorizationError;
import com.company.alop.iam.api.dto.PlatformAuthorizationRequest;
import com.company.alop.iam.api.dto.PlatformAuthorizationResponse;
import com.company.alop.iam.application.service.PlatformAuthorizationDecision;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PlatformAuthorizationControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void validAuthorizedCallReturns200WithUserIdAndPermissionCode() {
        AtomicReference<String> seenToken = new AtomicReference<>();
        AtomicReference<String> seenPermission = new AtomicReference<>();
        PlatformAuthorizationController controller = new PlatformAuthorizationController((token, perm) -> {
            seenToken.set(token);
            seenPermission.set(perm);
            return new PlatformAuthorizationDecision(42L, perm);
        });

        ResponseEntity<?> response = controller.authorize("Bearer signed-jwt",
                new PlatformAuthorizationRequest("platform:tenant:create"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(new PlatformAuthorizationResponse(42L, "platform:tenant:create"), response.getBody());
        assertEquals("signed-jwt", seenToken.get());
        assertEquals("platform:tenant:create", seenPermission.get());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "Basic abc", "Bearer", "Bearer   ", "Bearer a b",
            "Bearer bad\u0000tok", "Bearer bad\u007Ftok", "Bearer \u4ee4\u724c"})
    void missingOrMalformedAuthorizationReturns401WithoutCallingService(String header) {
        AtomicInteger calls = new AtomicInteger();
        PlatformAuthorizationController controller = new PlatformAuthorizationController((token, perm) -> {
            calls.incrementAndGet();
            return new PlatformAuthorizationDecision(42L, perm);
        });

        ResponseEntity<?> response = controller.authorize(header,
                new PlatformAuthorizationRequest("platform:tenant:create"));

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_CONTEXT_REQUIRED"), response.getBody());
        assertEquals(0, calls.get());
    }

    @Test
    void nullBodyOrBlankOrOversizedPermissionReturns400WithoutCallingService() {
        AtomicInteger calls = new AtomicInteger();
        PlatformAuthorizationController controller = new PlatformAuthorizationController((token, perm) -> {
            calls.incrementAndGet();
            return new PlatformAuthorizationDecision(42L, perm);
        });

        assertBadRequest(controller.authorize("Bearer signed-jwt", null));
        assertBadRequest(controller.authorize("Bearer signed-jwt", new PlatformAuthorizationRequest(null)));
        assertBadRequest(controller.authorize("Bearer signed-jwt", new PlatformAuthorizationRequest("   ")));
        assertBadRequest(controller.authorize("Bearer signed-jwt", new PlatformAuthorizationRequest("p".repeat(129))));
        assertEquals(0, calls.get());
    }

    @Test
    void mapsDeniedContextSqlAndUnexpectedFailuresWithoutLeakingTokenOrSql() {
        PlatformAuthorizationController denied = new PlatformAuthorizationController((token, perm) -> {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        });
        ResponseEntity<?> forbidden = denied.authorize("Bearer secret-jwt",
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_ACCESS_DENIED"), forbidden.getBody());

        PlatformAuthorizationController badToken = new PlatformAuthorizationController((token, perm) -> {
            throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
        });
        ResponseEntity<?> unauthorized = badToken.authorize("Bearer secret-jwt",
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.UNAUTHORIZED, unauthorized.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_CONTEXT_REQUIRED"), unauthorized.getBody());

        PlatformAuthorizationController sqlDown = new PlatformAuthorizationController((token, perm) -> {
            throw new SQLException("SELECT secret_sql failed for secret-jwt");
        });
        ResponseEntity<?> unavailable = sqlDown.authorize("Bearer secret-jwt",
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
        PlatformAuthorizationError err = assertInstanceOf(PlatformAuthorizationError.class, unavailable.getBody());
        assertEquals("IAM_UNAVAILABLE", err.code());
        assertFalse(err.toString().contains("secret-jwt"));
        assertFalse(err.toString().contains("secret_sql"));

        PlatformAuthorizationController runtimeBoom = new PlatformAuthorizationController((token, perm) -> {
            throw new IllegalStateException("internal failure");
        });
        ResponseEntity<?> runtimeUnavailable = runtimeBoom.authorize("Bearer secret-jwt",
                new PlatformAuthorizationRequest("platform:tenant:create"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, runtimeUnavailable.getStatusCode());
        assertEquals(new PlatformAuthorizationError("IAM_UNAVAILABLE"), runtimeUnavailable.getBody());
    }

    @Test
    void mockMvcExposesInternalPlatformAuthorizePathAndMapsMalformedJsonTo400() throws Exception {
        PlatformAuthorizationController controller = new PlatformAuthorizationController(
                (token, perm) -> new PlatformAuthorizationDecision(42L, perm));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        var ok = mockMvc.perform(MockMvcRequestBuilders.post("/internal/iam/v1/platform/authorize")
                        .header("Authorization", "Bearer signed-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissionCode\":\"platform:tenant:create\"}"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andReturn();
        var okJson = JSON.readTree(ok.getResponse().getContentAsString());
        assertEquals(42L, okJson.path("userId").asLong());
        assertEquals("platform:tenant:create", okJson.path("permissionCode").asText());

        var bad = mockMvc.perform(MockMvcRequestBuilders.post("/internal/iam/v1/platform/authorize")
                        .header("Authorization", "Bearer signed-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{malformed-json"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andReturn();
        var badJson = JSON.readTree(bad.getResponse().getContentAsString());
        assertEquals("TENANT_INVALID_REQUEST", badJson.path("code").asText());
    }

    private static void assertBadRequest(ResponseEntity<?> response) {
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(new PlatformAuthorizationError("TENANT_INVALID_REQUEST"), response.getBody());
    }
}
