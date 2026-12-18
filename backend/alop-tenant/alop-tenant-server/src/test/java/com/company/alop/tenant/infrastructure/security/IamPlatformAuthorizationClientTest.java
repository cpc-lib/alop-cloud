package com.company.alop.tenant.infrastructure.security;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.security.PlatformActor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

class IamPlatformAuthorizationClientTest {
    @Test
    void maps200ToPlatformActorAndSendsBearerAndPermission() {
        AtomicReference<URI> capturedUri = new AtomicReference<>();
        AtomicReference<HttpMethod> capturedMethod = new AtomicReference<>();
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();

        RestClient restClient = restClient((uri, method, headers, body) -> {
            capturedUri.set(uri);
            capturedMethod.set(method);
            capturedAuth.set(headers.getFirst(HttpHeaders.AUTHORIZATION));
            capturedBody.set(body);
            return response(HttpStatus.OK, "{\"userId\":42,\"permissionCode\":\"platform:tenant:create\"}");
        });
        IamPlatformAuthorizationClient client = new IamPlatformAuthorizationClient(restClient);

        PlatformActor actor = client.authorize("Bearer valid-token", "platform:tenant:create");

        assertEquals(42L, actor.userId());
        assertEquals(HttpMethod.POST, capturedMethod.get());
        assertEquals("/internal/iam/v1/platform/authorize", capturedUri.get().getPath());
        assertEquals("Bearer valid-token", capturedAuth.get());
        assertTrue(capturedBody.get().contains("\"permissionCode\":\"platform:tenant:create\""));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "Basic abc", "Bearer", "Bearer   ", "Bearer a b",
            "Bearer abc\u0000def", "Bearer abc\u007Fdef", "Bearer \u4ee4\u724c"})
    void rejectsMissingOrMalformedAuthorizationBeforeNetworkIo(String header) {
        AtomicInteger calls = new AtomicInteger();
        RestClient restClient = restClient((uri, method, headers, body) -> {
            calls.incrementAndGet();
            return response(HttpStatus.OK, "{\"userId\":42,\"permissionCode\":\"platform:tenant:create\"}");
        });
        IamPlatformAuthorizationClient client = new IamPlatformAuthorizationClient(restClient);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.authorize(header, "platform:tenant:create"));

        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
        assertEquals(0, calls.get());
    }

    @Test
    void rejectsOversizedBearerTokenBeforeNetworkIo() {
        AtomicInteger calls = new AtomicInteger();
        RestClient restClient = restClient((uri, method, headers, body) -> {
            calls.incrementAndGet();
            return response(HttpStatus.OK, "{\"userId\":42,\"permissionCode\":\"platform:tenant:create\"}");
        });
        IamPlatformAuthorizationClient client = new IamPlatformAuthorizationClient(restClient);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.authorize("Bearer " + "a".repeat(8193), "platform:tenant:create"));

        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
        assertEquals(0, calls.get());
    }

    @Test
    void doesNotReadBodyOn401Or403SoBrokenErrorStreamStillDenies() {
        RestClient restClient = restClient((uri, method, headers, body) -> new ClientHttpResponse() {
            @Override
            public HttpStatusCode getStatusCode() {
                return HttpStatus.FORBIDDEN;
            }

            @Override
            public String getStatusText() {
                return "Forbidden";
            }

            @Override
            public void close() {
            }

            @Override
            public InputStream getBody() throws IOException {
                throw new IOException("broken error body stream");
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }
        });
        IamPlatformAuthorizationClient client = new IamPlatformAuthorizationClient(restClient);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.authorize("Bearer valid-token", "platform:tenant:create"));

        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void maps401And403ToTenantAccessDenied(int status) {
        RestClient restClient = restClient((uri, method, headers, body) ->
                response(HttpStatus.valueOf(status), "{\"code\":\"TENANT_ACCESS_DENIED\"}"));
        IamPlatformAuthorizationClient client = new IamPlatformAuthorizationClient(restClient);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.authorize("Bearer denied-token", "platform:tenant:create"));

        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "500",
            "503",
            "timeout",
            "empty200",
            "malformed200",
            "zeroUser200",
            "wrongPermission200"
    })
    void mapsTimeout5xxAndMalformed200ToTenantCreateNotReady(String scenario) {
        RestClient restClient = restClient((uri, method, headers, body) -> switch (scenario) {
            case "500" -> response(HttpStatus.INTERNAL_SERVER_ERROR, "{}");
            case "503" -> response(HttpStatus.SERVICE_UNAVAILABLE, "{\"code\":\"IAM_UNAVAILABLE\"}");
            case "timeout" -> throw new SocketTimeoutException("read timed out");
            case "empty200" -> response(HttpStatus.OK, "");
            case "malformed200" -> response(HttpStatus.OK, "{not-json");
            case "zeroUser200" -> response(HttpStatus.OK, "{\"userId\":0,\"permissionCode\":\"platform:tenant:create\"}");
            case "wrongPermission200" -> response(HttpStatus.OK, "{\"userId\":42,\"permissionCode\":\"platform:tenant:suspend\"}");
            default -> throw new AssertionError(scenario);
        });
        IamPlatformAuthorizationClient client = new IamPlatformAuthorizationClient(restClient);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> client.authorize("Bearer valid-token", "platform:tenant:create"));

        assertEquals(TenantCreateErrors.TENANT_CREATE_NOT_READY, failure.error());
    }

    @Test
    void propertiesRequireHttpsBaseUrlSslBundleAndBoundedTimeout() {
        IamPlatformAuthorizationClientProperties valid = new IamPlatformAuthorizationClientProperties();
        valid.setBaseUrl(URI.create("https://iam.internal:8443"));
        valid.setSslBundle("iam-client");
        valid.setTimeout(Duration.ofMillis(500));
        assertDoesNotThrow(valid::validate);

        IamPlatformAuthorizationClientProperties httpUrl = new IamPlatformAuthorizationClientProperties();
        httpUrl.setBaseUrl(URI.create("http://iam.internal:8080"));
        httpUrl.setSslBundle("iam-client");
        assertThrows(IllegalStateException.class, httpUrl::validate);

        IamPlatformAuthorizationClientProperties missingBundle = new IamPlatformAuthorizationClientProperties();
        missingBundle.setBaseUrl(URI.create("https://iam.internal:8443"));
        missingBundle.setSslBundle(" ");
        assertThrows(IllegalStateException.class, missingBundle::validate);

        IamPlatformAuthorizationClientProperties tooSlow = new IamPlatformAuthorizationClientProperties();
        tooSlow.setBaseUrl(URI.create("https://iam.internal:8443"));
        tooSlow.setSslBundle("iam-client");
        tooSlow.setTimeout(Duration.ofSeconds(6));
        assertThrows(IllegalStateException.class, tooSlow::validate);

        IamPlatformAuthorizationClientProperties zeroTimeout = new IamPlatformAuthorizationClientProperties();
        zeroTimeout.setBaseUrl(URI.create("https://iam.internal:8443"));
        zeroTimeout.setSslBundle("iam-client");
        zeroTimeout.setTimeout(Duration.ZERO);
        assertThrows(IllegalStateException.class, zeroTimeout::validate);
    }

    @FunctionalInterface
    private interface Responder {
        ClientHttpResponse respond(URI uri, HttpMethod method, HttpHeaders headers, String body) throws IOException;
    }

    private static RestClient restClient(Responder responder) {
        ClientHttpRequestFactory factory = (uri, httpMethod) -> new ClientHttpRequest() {
            private final HttpHeaders headers = new HttpHeaders();
            private final ByteArrayOutputStream body = new ByteArrayOutputStream();
            private final java.util.Map<String, Object> attributes = new java.util.HashMap<>();

            @Override
            public HttpMethod getMethod() {
                return httpMethod;
            }

            @Override
            public URI getURI() {
                return uri;
            }

            @Override
            public java.util.Map<String, Object> getAttributes() {
                return attributes;
            }

            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }

            @Override
            public OutputStream getBody() {
                return body;
            }

            @Override
            public ClientHttpResponse execute() throws IOException {
                return responder.respond(uri, httpMethod, headers,
                        body.toString(StandardCharsets.UTF_8));
            }
        };
        return RestClient.builder()
                .baseUrl("https://iam.internal:8443")
                .requestFactory(factory)
                .build();
    }

    private static ClientHttpResponse response(HttpStatus status, String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setContentLength(bytes.length);
        return new ClientHttpResponse() {
            @Override
            public HttpStatusCode getStatusCode() {
                return status;
            }

            @Override
            public String getStatusText() {
                return status.getReasonPhrase();
            }

            @Override
            public void close() {
            }

            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }
        };
    }
}
