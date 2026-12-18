package com.company.alop.iam.infrastructure.config;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

/** Shared fail-fast RS256 HTTPS JWKS decoder configuration for IAM internal verification endpoints. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IamJwtProperties.class)
public class IamJwtConfiguration {
    static final int MAX_JWKS_BYTES = 256 * 1024;

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder iamJwtDecoder(IamJwtProperties properties) {
        properties.validate();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.getJwkSetUri().trim())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .restOperations(jwkRestTemplate(properties.getJwkTimeout()))
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        decoder.setClaimSetConverter(claimSetConverter());
        return decoder;
    }

    /**
     * Prevents Spring Security's default MappedJwtClaimSetConverter from synthesizing
     * a future {@code iat = exp - 1s} when a valid RFC 7519 JWT omits {@code iat}.
     */
    public static Converter<Map<String, Object>, Map<String, Object>> claimSetConverter() {
        MappedJwtClaimSetConverter delegate = MappedJwtClaimSetConverter.withDefaults(Map.of());
        return rawClaims -> {
            boolean hadIat = rawClaims != null && rawClaims.get("iat") != null;
            Map<String, Object> converted = new LinkedHashMap<>(delegate.convert(rawClaims));
            if (!hadIat) {
                converted.remove("iat");
            }
            return converted;
        };
    }

    static RestTemplate jwkRestTemplate(Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        RestTemplate restTemplate = new RestTemplate(factory);
        restTemplate.setInterceptors(List.of((request, body, execution) -> {
            ClientHttpResponse response = execution.execute(request, body);
            long contentLength = response.getHeaders().getContentLength();
            if (contentLength > MAX_JWKS_BYTES) {
                response.close();
                throw new IOException("JWKS response exceeds maximum size of " + MAX_JWKS_BYTES + " bytes");
            }
            return new BoundedClientHttpResponse(response, MAX_JWKS_BYTES);
        }));
        return restTemplate;
    }

    private static final class BoundedClientHttpResponse implements ClientHttpResponse {
        private final ClientHttpResponse delegate;
        private final int maxBytes;

        private BoundedClientHttpResponse(ClientHttpResponse delegate, int maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return delegate.getStatusCode();
        }

        @Override
        public String getStatusText() throws IOException {
            return delegate.getStatusText();
        }

        @Override
        public void close() {
            delegate.close();
        }

        @Override
        public InputStream getBody() throws IOException {
            return new BoundedInputStream(delegate.getBody(), maxBytes);
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }
    }

    private static final class BoundedInputStream extends FilterInputStream {
        private final int maxBytes;
        private int bytesRead;

        private BoundedInputStream(InputStream in, int maxBytes) {
            super(in);
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value != -1 && ++bytesRead > maxBytes) {
                throw new IOException("JWKS response exceeds maximum size of " + maxBytes + " bytes");
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int count = super.read(b, off, len);
            if (count > 0) {
                bytesRead += count;
                if (bytesRead > maxBytes) {
                    throw new IOException("JWKS response exceeds maximum size of " + maxBytes + " bytes");
                }
            }
            return count;
        }
    }
}
