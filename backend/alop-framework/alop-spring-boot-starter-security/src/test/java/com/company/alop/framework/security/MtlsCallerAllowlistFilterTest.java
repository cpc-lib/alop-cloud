package com.company.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.security.MtlsCallerAllowlistFilter.PathRule;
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
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class MtlsCallerAllowlistFilterTest {

  @Test
  void enforcesPerPathX509CnDnsAndSpiffeSanAllowlists() throws Exception {
    MtlsCallerAllowlistFilter filter = new MtlsCallerAllowlistFilter(List.of(
        new PathRule("/internal/iam/v1/membership/", Set.of("alop-gateway", "spiffe://alop/ns/prod/sa/gateway", "gateway.alop.internal")),
        new PathRule("/internal/iam/v1/platform/", Set.of("alop-tenant"))));

    // 1. Missing certificate on protected internal path -> 403
    MockHttpServletResponse r1 = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest("POST", "/internal/iam/v1/membership/verify"), r1, new MockFilterChain());
    assertEquals(403, r1.getStatus());
    assertTrue(r1.getContentAsString().contains("MTLS_CLIENT_CERT_REQUIRED"));

    // 2. Wrong caller CN calling /platform/authorize -> 403
    MockHttpServletRequest req2 = new MockHttpServletRequest("POST", "/internal/iam/v1/platform/authorize");
    req2.setAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE, new X509Certificate[] {stubCert("CN=alop-gateway", List.of())});
    MockHttpServletResponse r2 = new MockHttpServletResponse();
    filter.doFilter(req2, r2, new MockFilterChain());
    assertEquals(403, r2.getStatus());
    assertTrue(r2.getContentAsString().contains("MTLS_CALLER_FORBIDDEN"));

    // 3. Matching CN -> 200
    MockHttpServletRequest req3 = new MockHttpServletRequest("POST", "/internal/iam/v1/platform/authorize");
    req3.setAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE, new X509Certificate[] {stubCert("CN=alop-tenant,O=ALOP", List.of())});
    MockHttpServletResponse r3 = new MockHttpServletResponse();
    filter.doFilter(req3, r3, new MockFilterChain());
    assertEquals(200, r3.getStatus());

    // 4. Matching SPIFFE URI SAN -> 200
    MockHttpServletRequest req4 = new MockHttpServletRequest("POST", "/internal/iam/v1/membership/verify");
    req4.setAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE, new X509Certificate[] {
        stubCert("CN=unrelated", List.of(List.of(6, "spiffe://alop/ns/prod/sa/gateway")))});
    MockHttpServletResponse r4 = new MockHttpServletResponse();
    filter.doFilter(req4, r4, new MockFilterChain());
    assertEquals(200, r4.getStatus());

    // 5. Matching DNS SAN -> 200
    MockHttpServletRequest req5 = new MockHttpServletRequest("POST", "/internal/iam/v1/membership/verify");
    req5.setAttribute(MtlsCallerAllowlistFilter.X509_ATTRIBUTE, new X509Certificate[] {
        stubCert("CN=unrelated", List.of(List.of(2, "gateway.alop.internal")))});
    MockHttpServletResponse r5 = new MockHttpServletResponse();
    filter.doFilter(req5, r5, new MockFilterChain());
    assertEquals(200, r5.getStatus());

    // 6. Unmatched path (e.g., Actuator health) -> bypasses allowlist
    MockHttpServletResponse r6 = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health/readiness"), r6, new MockFilterChain());
    assertEquals(200, r6.getStatus());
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
