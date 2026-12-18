package com.company.alop.framework.security;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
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

/**
 * Spring Boot auto-configuration wiring {@link DownstreamTenantJwtFilter} with a fail-fast
 * RS256 HTTPS JWKS decoder (256KB cap, no redirects, optional mTLS {@link SslBundles}).
 * Reuses an existing {@link JwtDecoder} bean if the host service (e.g. {@code alop-iam-server})
 * already registers one.
 */
@AutoConfiguration
@ConditionalOnClass(FilterRegistrationBean.class)
@EnableConfigurationProperties(DownstreamJwtSecurityProperties.class)
@ConditionalOnProperty(prefix = "alop.security.downstream", name = "jwk-set-uri")
public class AlopDownstreamSecurityAutoConfiguration {

  static final int MAX_JWKS_BYTES = 256 * 1024;

  @Bean(name = "downstreamJwtDecoder")
  @ConditionalOnMissingBean(JwtDecoder.class)
  @ConditionalOnProperty(prefix = "alop.security.downstream", name = "enabled", havingValue = "true", matchIfMissing = true)
  JwtDecoder downstreamJwtDecoder(
      DownstreamJwtSecurityProperties properties,
      ObjectProvider<SslBundles> sslBundlesProvider) {
    properties.validate();
    SslBundle sslBundle = resolveOptionalSslBundle(properties.getSslBundle(), sslBundlesProvider);
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.getJwkSetUri().trim())
        .jwsAlgorithm(SignatureAlgorithm.RS256)
        .restOperations(boundedRestTemplate(properties.getJwkTimeout(), sslBundle))
        .build();
    decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
    decoder.setClaimSetConverter(claimSetConverter());
    return decoder;
  }

  @Bean
  @ConditionalOnMissingBean(DownstreamTenantJwtFilter.class)
  @ConditionalOnProperty(prefix = "alop.security.downstream", name = "enabled", havingValue = "true", matchIfMissing = true)
  DownstreamTenantJwtFilter downstreamTenantJwtFilter(
      JwtDecoder jwtDecoder,
      DownstreamJwtSecurityProperties properties) {
    properties.validate();
    return new DownstreamTenantJwtFilter(
        jwtDecoder,
        properties.getIssuer(),
        properties.getAudience(),
        properties.getProtectedPathPrefix(),
        properties.getPublicPaths(),
        Clock.systemUTC());
  }

  @Bean
  @ConditionalOnProperty(prefix = "alop.security.downstream", name = "enabled", havingValue = "true", matchIfMissing = true)
  FilterRegistrationBean<DownstreamTenantJwtFilter> downstreamTenantJwtFilterRegistration(
      DownstreamTenantJwtFilter filter) {
    FilterRegistrationBean<DownstreamTenantJwtFilter> reg = new FilterRegistrationBean<>(filter);
    reg.setOrder(Ordered.HIGHEST_PRECEDENCE);
    reg.addUrlPatterns("/*");
    return reg;
  }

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

  private static SslBundle resolveOptionalSslBundle(
      String bundleName, ObjectProvider<SslBundles> sslBundlesProvider) {
    if (bundleName == null || bundleName.isBlank()) {
      return null;
    }
    SslBundles bundles = sslBundlesProvider != null ? sslBundlesProvider.getIfAvailable() : null;
    if (bundles == null) {
      throw new IllegalStateException(
          "alop.security.downstream.ssl-bundle is set but no SslBundles bean is available");
    }
    return bundles.getBundle(bundleName.trim());
  }

  static RestTemplate boundedRestTemplate(Duration timeout, SslBundle sslBundle) {
    HttpClient.Builder builder = HttpClient.newBuilder()
        .connectTimeout(timeout)
        .followRedirects(HttpClient.Redirect.NEVER);
    if (sslBundle != null) {
      SSLParameters sslParams = new SSLParameters();
      sslParams.setEndpointIdentificationAlgorithm("HTTPS");
      builder.sslContext(sslBundle.createSslContext()).sslParameters(sslParams);
    }
    HttpClient httpClient = builder.build();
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

    @Override public HttpStatusCode getStatusCode() throws IOException { return delegate.getStatusCode(); }
    @Override public String getStatusText() throws IOException { return delegate.getStatusText(); }
    @Override public void close() { delegate.close(); }
    @Override public InputStream getBody() throws IOException { return new BoundedInputStream(delegate.getBody(), maxBytes); }
    @Override public HttpHeaders getHeaders() { return delegate.getHeaders(); }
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
