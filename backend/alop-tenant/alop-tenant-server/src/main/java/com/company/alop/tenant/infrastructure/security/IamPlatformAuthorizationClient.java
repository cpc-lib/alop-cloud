package com.company.alop.tenant.infrastructure.security;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

/** Fail-closed HTTPS/mTLS client for IAM's internal platform authorization endpoint. */
public final class IamPlatformAuthorizationClient implements PlatformAuthorizationPort {
    private static final String AUTHORIZE_PATH = "/internal/iam/v1/platform/authorize";
    private static final int MAX_BEARER_TOKEN_LENGTH = 8192;
    private static final int MAX_RESPONSE_BODY_BYTES = 65536;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient restClient;

    public IamPlatformAuthorizationClient(RestClient restClient) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
    }

    @Override
    public PlatformActor authorize(String authorization, String permissionCode) {
        String bearer = requireBearerHeader(authorization);
        if (permissionCode == null || permissionCode.isBlank()) {
            throw new BusinessException(TenantCreateErrors.TENANT_INVALID_REQUEST);
        }
        try {
            String requestBody = JSON.writeValueAsString(Map.of("permissionCode", permissionCode));
            return restClient.post()
                    .uri(AUTHORIZE_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .exchange((req, res) -> mapResponse(res, permissionCode));
        } catch (BusinessException failure) {
            throw failure;
        } catch (JsonProcessingException | RuntimeException failure) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
    }

    private static PlatformActor mapResponse(ClientHttpResponse response, String expectedPermission)
            throws IOException {
        int code = response.getStatusCode().value();
        if (code == 401 || code == 403) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        if (code != 200) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
        InputStream bodyStream = response.getBody();
        if (bodyStream == null) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
        byte[] body = bodyStream.readNBytes(MAX_RESPONSE_BODY_BYTES + 1);
        if (body.length == 0 || body.length > MAX_RESPONSE_BODY_BYTES) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (IOException invalid) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
        if (root == null || !root.isObject()) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
        JsonNode userIdNode = root.path("userId");
        JsonNode permissionNode = root.path("permissionCode");
        if (!userIdNode.isIntegralNumber() || !userIdNode.canConvertToLong() || userIdNode.longValue() <= 0
                || !permissionNode.isTextual() || !expectedPermission.equals(permissionNode.textValue())) {
            throw new BusinessException(TenantCreateErrors.TENANT_CREATE_NOT_READY);
        }
        return new PlatformActor(userIdNode.longValue());
    }

    private static String requireBearerHeader(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        String token = authorization.substring("Bearer ".length());
        if (token.isEmpty() || token.length() > MAX_BEARER_TOKEN_LENGTH) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
            }
        }
        return authorization;
    }
}
