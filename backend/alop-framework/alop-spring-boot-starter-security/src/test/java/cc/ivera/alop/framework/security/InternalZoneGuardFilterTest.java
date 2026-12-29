package cc.ivera.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.security.Principal;
import java.security.PublicKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class InternalZoneGuardFilterTest {

  private static final String TOKEN = "0123456789abcdef0123456789abcdef";

  private static InternalZoneSecurityProperties tokenProperties() {
    InternalZoneSecurityProperties p = new InternalZoneSecurityProperties();
    p.setEnabled(true);
    p.setToken(TOKEN);
    return p;
  }

  @Test
  void disabledByDefaultIsAPassThrough() throws Exception {
    InternalZoneSecurityProperties p = new InternalZoneSecurityProperties();
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(p);

    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1"), response,
        new MockFilterChain());
    assertEquals(200, response.getStatus());
  }

  @Test
  void rejectsMissingWrongTokenAndMissingTenant() throws Exception {
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(tokenProperties());

    // 1. No token -> 403
    MockHttpServletResponse r1 = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1"), r1,
        new MockFilterChain());
    assertEquals(403, r1.getStatus());
    assertTrue(r1.getContentAsString().contains("INTERNAL_TOKEN_REQUIRED"));

    // 2. Wrong token -> 403 (constant-time compare, no detail leak)
    MockHttpServletRequest wrong = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    wrong.addHeader(InternalTokenVerifier.HEADER_NAME, "ffffffffffffffffffffffffffffffff");
    MockHttpServletResponse r2 = new MockHttpServletResponse();
    filter.doFilter(wrong, r2, new MockFilterChain());
    assertEquals(403, r2.getStatus());

    // 3. Valid token but no tenant header -> 403 (never widens to all tenants)
    MockHttpServletRequest noTenant = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    noTenant.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    MockHttpServletResponse r3 = new MockHttpServletResponse();
    filter.doFilter(noTenant, r3, new MockFilterChain());
    assertEquals(403, r3.getStatus());
    assertTrue(r3.getContentAsString().contains("INTERNAL_TENANT_REQUIRED"));

    // 4. Valid token + malformed tenant -> 403
    MockHttpServletRequest badTenant = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    badTenant.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    badTenant.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "0");
    MockHttpServletResponse r4 = new MockHttpServletResponse();
    filter.doFilter(badTenant, r4, new MockFilterChain());
    assertEquals(403, r4.getStatus());
  }

  @Test
  void allowsValidCallerAndStripsInternalCredentialDownstream() throws Exception {
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(tokenProperties());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    request.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    request.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "10");
    AtomicReference<String> seenToken = new AtomicReference<>("unset");
    AtomicReference<String> seenTenant = new AtomicReference<>();
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, (req, res) -> {
      jakarta.servlet.http.HttpServletRequest http = (jakarta.servlet.http.HttpServletRequest) req;
      seenToken.set(http.getHeader(InternalTokenVerifier.HEADER_NAME));
      seenTenant.set(http.getHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER));
    });

    assertEquals(200, response.getStatus());
    assertNull(seenToken.get(), "internal token must not be readable by controllers");
    assertEquals("10", seenTenant.get());
  }

  @Test
  void downstreamInternalTokenVerifierAcceptsStrippedRequestOnlyForMatchingTokenAndClearsAfterFilter()
      throws Exception {
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(tokenProperties());

    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/invoice-quota/reserve");
    request.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    request.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "100");
    InternalTokenVerifier matchingVerifier = new InternalTokenVerifier(TOKEN);
    InternalTokenVerifier mismatchVerifier = new InternalTokenVerifier("f".repeat(32));
    AtomicReference<InternalTokenVerifier.Result> matchingResult = new AtomicReference<>();
    AtomicReference<InternalTokenVerifier.Result> mismatchResult = new AtomicReference<>();
    AtomicReference<String> seenHeader = new AtomicReference<>("unset");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, (req, res) -> {
      jakarta.servlet.http.HttpServletRequest http = (jakarta.servlet.http.HttpServletRequest) req;
      String header = http.getHeader(InternalTokenVerifier.HEADER_NAME);
      seenHeader.set(header);
      matchingResult.set(matchingVerifier.verify(header));
      mismatchResult.set(mismatchVerifier.verify(header));
    });

    assertEquals(200, response.getStatus());
    assertNull(seenHeader.get(), "raw X-Internal-Token header must remain stripped");
    assertEquals(InternalTokenVerifier.Result.ALLOWED, matchingResult.get());
    assertEquals(InternalTokenVerifier.Result.DENIED, mismatchResult.get());
    // ThreadLocal verified context must be cleaned up immediately after filter exit
    assertEquals(InternalTokenVerifier.Result.DENIED, matchingVerifier.verify(null));
  }

  @Test
  void disabledFilterPassesThroughRawHeaderWithoutSettingVerifiedContext() throws Exception {
    InternalZoneSecurityProperties p = new InternalZoneSecurityProperties();
    p.setEnabled(false);
    p.setToken(TOKEN);
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(p);

    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/v1/invoice-quota/reserve");
    request.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    AtomicReference<String> seenHeader = new AtomicReference<>();
    AtomicReference<InternalTokenVerifier.Result> nullVerifyResult = new AtomicReference<>();
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, (req, res) -> {
      jakarta.servlet.http.HttpServletRequest http = (jakarta.servlet.http.HttpServletRequest) req;
      seenHeader.set(http.getHeader(InternalTokenVerifier.HEADER_NAME));
      nullVerifyResult.set(new InternalTokenVerifier(TOKEN).verify(null));
    });

    assertEquals(200, response.getStatus());
    assertEquals(TOKEN, seenHeader.get());
    assertEquals(InternalTokenVerifier.Result.DENIED, nullVerifyResult.get());
  }

  @Test
  void nonInternalPathsBypassTokenRequirement() throws Exception {
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(tokenProperties());
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health/readiness"), response,
        new MockFilterChain());
    assertEquals(200, response.getStatus());
  }

  @Test
  void exemptExactPathAllowsMissingTenantButStillRequiresCredentials() throws Exception {
    InternalZoneSecurityProperties p = tokenProperties();
    p.setTenantHeaderExemptPaths(Set.of("/internal/iam/v1/platform/authorize"));
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(p);

    // Exempt path + valid token + no tenant header -> allowed (platform-level endpoint)
    MockHttpServletRequest ok =
        new MockHttpServletRequest("POST", "/internal/iam/v1/platform/authorize");
    ok.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    MockHttpServletResponse r1 = new MockHttpServletResponse();
    filter.doFilter(ok, r1, new MockFilterChain());
    assertEquals(200, r1.getStatus());

    // Exemption must never relax token authentication: missing token still rejected
    MockHttpServletRequest noToken =
        new MockHttpServletRequest("POST", "/internal/iam/v1/platform/authorize");
    MockHttpServletResponse r2 = new MockHttpServletResponse();
    filter.doFilter(noToken, r2, new MockFilterChain());
    assertEquals(403, r2.getStatus());
    assertTrue(r2.getContentAsString().contains("INTERNAL_TOKEN_REQUIRED"));

    // A non-exempt path still requires the tenant header
    MockHttpServletRequest other =
        new MockHttpServletRequest("POST", "/internal/iam/v1/membership/verify");
    other.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    MockHttpServletResponse r3 = new MockHttpServletResponse();
    filter.doFilter(other, r3, new MockFilterChain());
    assertEquals(403, r3.getStatus());
    assertTrue(r3.getContentAsString().contains("INTERNAL_TENANT_REQUIRED"));
  }

  @Test
  void exemptPrefixCoversDynamicSubPathsButNotSiblings() throws Exception {
    InternalZoneSecurityProperties p = tokenProperties();
    p.setTenantHeaderExemptPaths(Set.of("/internal/tenant/v1/support-sessions"));
    p.setTenantHeaderExemptPathPrefixes(
        Set.of("/internal/tenant/v1/support-sessions/"));
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(p);

    // Exact collection path without tenant -> allowed
    MockHttpServletRequest collection =
        new MockHttpServletRequest("POST", "/internal/tenant/v1/support-sessions");
    collection.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    MockHttpServletResponse r1 = new MockHttpServletResponse();
    filter.doFilter(collection, r1, new MockFilterChain());
    assertEquals(200, r1.getStatus());

    // Dynamic revoke sub-path covered by the trailing-slash prefix
    MockHttpServletRequest dynamic =
        new MockHttpServletRequest("POST", "/internal/tenant/v1/support-sessions/998/revoke");
    dynamic.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    MockHttpServletResponse r2 = new MockHttpServletResponse();
    filter.doFilter(dynamic, r2, new MockFilterChain());
    assertEquals(200, r2.getStatus());

    // Sibling path sharing a string prefix must NOT be covered
    MockHttpServletRequest sibling =
        new MockHttpServletRequest("POST", "/internal/tenant/v1/support-sessions-evil");
    sibling.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    MockHttpServletResponse r3 = new MockHttpServletResponse();
    filter.doFilter(sibling, r3, new MockFilterChain());
    assertEquals(403, r3.getStatus());
    assertTrue(r3.getContentAsString().contains("INTERNAL_TENANT_REQUIRED"));
  }

  @Test
  void rejectsNonCanonicalInternalPaths() throws Exception {
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(tokenProperties());
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/../api/v1/secrets");
    request.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    request.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "10");
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    assertEquals(403, response.getStatus());
    assertTrue(response.getContentAsString().contains("INTERNAL_PATH_INVALID"));
  }

  @Test
  void mtlsAllowlistFailsClosedWithoutVerifiedPeer() throws Exception {
    InternalZoneSecurityProperties p = tokenProperties();
    p.setRequireMtls(true);
    p.setAllowedCallerIdentities(Set.of("alop-gateway"));
    InternalZoneGuardFilter filter = new InternalZoneGuardFilter(p);

    MockHttpServletRequest noCert = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    noCert.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    noCert.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "10");
    MockHttpServletResponse r1 = new MockHttpServletResponse();
    filter.doFilter(noCert, r1, new MockFilterChain());
    assertEquals(403, r1.getStatus());
    assertTrue(r1.getContentAsString().contains("MTLS_CALLER_FORBIDDEN"));

    MockHttpServletRequest wrongCert = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    wrongCert.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    wrongCert.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "10");
    wrongCert.setAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE,
        new X509Certificate[] {stubCert("CN=alop-crm", List.of())});
    MockHttpServletResponse r2 = new MockHttpServletResponse();
    filter.doFilter(wrongCert, r2, new MockFilterChain());
    assertEquals(403, r2.getStatus());

    MockHttpServletRequest allowed = new MockHttpServletRequest("GET", "/internal/crm/v1/customers/1");
    allowed.addHeader(InternalTokenVerifier.HEADER_NAME, TOKEN);
    allowed.addHeader(DownstreamTenantJwtFilter.TENANT_ID_HEADER, "10");
    allowed.setAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE,
        new X509Certificate[] {stubCert("CN=alop-gateway", List.of())});
    MockHttpServletResponse r3 = new MockHttpServletResponse();
    filter.doFilter(allowed, r3, new MockFilterChain());
    assertEquals(200, r3.getStatus());
  }

  @Test
  void guardReusesSharedInternalAuthTokenWhenZoneTokenIsUnset() {
    InternalZoneSecurityProperties p = new InternalZoneSecurityProperties();
    p.setEnabled(true);
    MockEnvironment env = new MockEnvironment().withProperty("alop.internal.auth-token", TOKEN);

    new AlopInternalZoneSecurityAutoConfiguration().internalZoneGuardFilter(p, env);

    assertTrue(p.hasToken());
    assertEquals(TOKEN, p.getToken());
    p.validate();
  }

  @Test
  void guardKeepsExplicitZoneTokenOverSharedProperty() {
    InternalZoneSecurityProperties p = tokenProperties();
    MockEnvironment env =
        new MockEnvironment().withProperty("alop.internal.auth-token", "f".repeat(32));

    new AlopInternalZoneSecurityAutoConfiguration().internalZoneGuardFilter(p, env);

    assertEquals(TOKEN, p.getToken());
  }

  @Test
  void propertiesFailFastOnUnsafeConfigurations() {
    InternalZoneSecurityProperties enabledButEmpty = new InternalZoneSecurityProperties();
    enabledButEmpty.setEnabled(true);
    assertThrows(IllegalArgumentException.class, enabledButEmpty::validate);

    InternalZoneSecurityProperties placeholder = new InternalZoneSecurityProperties();
    placeholder.setEnabled(true);
    placeholder.setToken("CHANGE_ME");
    assertThrows(IllegalArgumentException.class, placeholder::validate);

    InternalZoneSecurityProperties tooShort = new InternalZoneSecurityProperties();
    tooShort.setEnabled(true);
    tooShort.setToken("short");
    assertThrows(IllegalArgumentException.class, tooShort::validate);

    InternalZoneSecurityProperties wildcard = new InternalZoneSecurityProperties();
    wildcard.setPathPrefix("/internal/**");
    assertThrows(IllegalArgumentException.class, wildcard::validate);

    InternalZoneSecurityProperties mtlsNoAllowlist = new InternalZoneSecurityProperties();
    mtlsNoAllowlist.setEnabled(true);
    mtlsNoAllowlist.setRequireMtls(true);
    assertThrows(IllegalArgumentException.class, mtlsNoAllowlist::validate);

    InternalZoneSecurityProperties exemptOutsideZone = tokenProperties();
    exemptOutsideZone.setTenantHeaderExemptPaths(Set.of("/api/v1/platform/authorize"));
    assertThrows(IllegalArgumentException.class, exemptOutsideZone::validate);

    InternalZoneSecurityProperties exemptWildcard = tokenProperties();
    exemptWildcard.setTenantHeaderExemptPaths(Set.of("/internal/tenant/*"));
    assertThrows(IllegalArgumentException.class, exemptWildcard::validate);

    InternalZoneSecurityProperties exemptPrefixWithoutSlash = tokenProperties();
    exemptPrefixWithoutSlash.setTenantHeaderExemptPathPrefixes(
        Set.of("/internal/tenant/v1/support-sessions"));
    assertThrows(IllegalArgumentException.class, exemptPrefixWithoutSlash::validate);

    InternalZoneSecurityProperties exemptBlank = tokenProperties();
    exemptBlank.setTenantHeaderExemptPaths(Set.of("  "));
    assertThrows(IllegalArgumentException.class, exemptBlank::validate);

    InternalZoneSecurityProperties valid = tokenProperties();
    valid.setTenantHeaderExemptPaths(Set.of("/internal/iam/v1/platform/authorize"));
    valid.setTenantHeaderExemptPathPrefixes(
        Set.of("/internal/tenant/v1/support-sessions/"));
    valid.validate();
  }

  private static X509Certificate stubCert(String subjectDn, Collection<List<?>> sans) {
    return new X509Certificate() {
      @Override public X500Principal getSubjectX500Principal() { return new X500Principal(subjectDn); }
      @Override public Collection<List<?>> getSubjectAlternativeNames() { return sans; }
      @Override public void checkValidity() {}
      @Override public void checkValidity(Date date) {}
      @Override public int getVersion() { return 3; }
      @Override public BigInteger getSerialNumber() { return BigInteger.ONE; }
      @Override public Principal getIssuerDN() { return new X500Principal("CN=ca"); }
      @Override public Principal getSubjectDN() { return new X500Principal(subjectDn); }
      @Override public Date getNotBefore() { return new Date(0); }
      @Override public Date getNotAfter() { return new Date(Long.MAX_VALUE); }
      @Override public byte[] getTBSCertificate() throws CertificateEncodingException { return new byte[0]; }
      @Override public byte[] getSignature() { return new byte[0]; }
      @Override public String getSigAlgName() { return "SHA256withRSA"; }
      @Override public String getSigAlgOID() { return "1.2.840.113549.1.1.11"; }
      @Override public byte[] getSigAlgParams() { return new byte[0]; }
      @Override public boolean[] getIssuerUniqueID() { return null; }
      @Override public boolean[] getSubjectUniqueID() { return null; }
      @Override public boolean[] getKeyUsage() { return null; }
      @Override public int getBasicConstraints() { return -1; }
      @Override public byte[] getEncoded() throws CertificateEncodingException { return new byte[0]; }
      @Override public void verify(PublicKey key) throws CertificateException {}
      @Override public void verify(PublicKey key, String sigProvider) throws CertificateException {}
      @Override public String toString() { return subjectDn; }
      @Override public PublicKey getPublicKey() { return null; }
      @Override public Set<String> getCriticalExtensionOIDs() { return Set.of(); }
      @Override public byte[] getExtensionValue(String oid) { return null; }
      @Override public Set<String> getNonCriticalExtensionOIDs() { return Set.of(); }
      @Override public boolean hasUnsupportedCriticalExtension() { return false; }
    };
  }
}
