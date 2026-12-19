package com.company.alop.framework.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces per-path mTLS X.509 caller allowlists using the verified peer leaf certificate's
 * Subject CN, DNS SAN (type 2), and URI/SPIFFE SAN (type 6). Fails closed with HTTP 403
 * on any matching path when the peer certificate is absent or not explicitly allowed.
 */
public final class MtlsCallerAllowlistFilter extends OncePerRequestFilter {

  public static final String X509_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";

  public record PathRule(String pathPrefix, Set<String> allowedIdentities) {
    public PathRule {
      if (pathPrefix == null || pathPrefix.isBlank() || !pathPrefix.startsWith("/")) {
        throw new IllegalArgumentException("pathPrefix must start with '/'");
      }
      if (allowedIdentities == null || allowedIdentities.isEmpty()) {
        throw new IllegalArgumentException("allowedIdentities must not be empty");
      }
      allowedIdentities = Set.copyOf(allowedIdentities);
    }
  }

  private final List<PathRule> rules;

  public MtlsCallerAllowlistFilter(List<PathRule> rules) {
    this.rules = List.copyOf(Objects.requireNonNull(rules, "rules must not be null"));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String path = request.getRequestURI();
    PathRule matched = findMatchingRule(path);
    if (matched == null) {
      filterChain.doFilter(request, response);
      return;
    }
    Object attr = request.getAttribute(X509_ATTRIBUTE);
    if (!(attr instanceof X509Certificate[] certs) || certs.length == 0 || certs[0] == null) {
      writeForbidden(response, "MTLS_CLIENT_CERT_REQUIRED", "Verified mTLS client certificate is required");
      return;
    }
    Set<String> identities = extractIdentities(certs[0]);
    boolean allowed = identities.stream().anyMatch(matched.allowedIdentities()::contains);
    if (!allowed) {
      writeForbidden(response, "MTLS_CALLER_FORBIDDEN", "Client certificate identity is not authorized for path");
      return;
    }
    filterChain.doFilter(request, response);
  }

  private PathRule findMatchingRule(String path) {
    if (path == null) {
      return null;
    }
    for (PathRule rule : rules) {
      if (path.startsWith(rule.pathPrefix())) {
        return rule;
      }
    }
    return null;
  }

  static Set<String> extractIdentities(X509Certificate cert) {
    Set<String> out = new LinkedHashSet<>();
    String dn = cert.getSubjectX500Principal() != null ? cert.getSubjectX500Principal().getName() : null;
    if (dn != null && !dn.isBlank()) {
      try {
        LdapName ldapName = new LdapName(dn);
        for (Rdn rdn : ldapName.getRdns()) {
          if ("CN".equalsIgnoreCase(rdn.getType()) && rdn.getValue() != null) {
            String cn = rdn.getValue().toString().trim();
            if (!cn.isEmpty()) {
              out.add(cn);
            }
          }
        }
      } catch (InvalidNameException ignored) {
        // Malformed DN yields no CN identity (fail closed).
      }
    }
    try {
      Collection<List<?>> sans = cert.getSubjectAlternativeNames();
      if (sans != null) {
        for (List<?> entry : sans) {
          if (entry != null && entry.size() >= 2 && entry.get(0) instanceof Integer type
              && (type == 2 || type == 6) && entry.get(1) instanceof String sanVal) {
            String trimmed = sanVal.trim();
            if (!trimmed.isEmpty()) {
              out.add(trimmed);
            }
          }
        }
      }
    } catch (CertificateParsingException ignored) {
      // Unparseable SAN yields no SAN identities (fail closed).
    }
    return out;
  }

  private static void writeForbidden(HttpServletResponse response, String code, String message) throws IOException {
    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
  }
}
