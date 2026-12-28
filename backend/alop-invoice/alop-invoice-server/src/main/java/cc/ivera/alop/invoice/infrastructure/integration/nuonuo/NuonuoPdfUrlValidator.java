package cc.ivera.alop.invoice.infrastructure.integration.nuonuo;

import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Strict SSRF guard for official Nuonuo e-invoice file URLs ({@code pdfUrl}, {@code ofdUrl}, {@code xmlUrl}).
 *
 * <p>Allows only HTTPS URLs (plus explicitly whitelisted local/sandbox hosts when configured) whose hostname
 * matches an official Nuonuo domain suffix ({@code nuonuo.com}, {@code nuonuocs.cn}, {@code jss.com.cn},
 * {@code kailingteck.com}) or an operator-configured allowlist.
 */
public final class NuonuoPdfUrlValidator {

  public static final Set<String> DEFAULT_OFFICIAL_DOMAINS = Set.of(
      "nuonuo.com",
      "nuonuocs.cn",
      "jss.com.cn",
      "kailingteck.com");

  private final Set<String> allowedDomains;
  private final boolean allowHttpForTestHosts;

  public NuonuoPdfUrlValidator() {
    this(DEFAULT_OFFICIAL_DOMAINS, false);
  }

  public NuonuoPdfUrlValidator(String extraAllowedHostsCsv, boolean allowHttpForTestHosts) {
    Set<String> merged = new LinkedHashSet<>(DEFAULT_OFFICIAL_DOMAINS);
    if (extraAllowedHostsCsv != null && !extraAllowedHostsCsv.isBlank()) {
      Arrays.stream(extraAllowedHostsCsv.split(","))
          .map(String::trim)
          .map(s -> s.toLowerCase(Locale.ROOT))
          .filter(s -> !s.isBlank())
          .forEach(merged::add);
    }
    this.allowedDomains = Set.copyOf(merged);
    this.allowHttpForTestHosts = allowHttpForTestHosts;
  }

  public NuonuoPdfUrlValidator(Set<String> allowedDomains, boolean allowHttpForTestHosts) {
    this.allowedDomains = allowedDomains == null || allowedDomains.isEmpty()
        ? DEFAULT_OFFICIAL_DOMAINS
        : Set.copyOf(allowedDomains);
    this.allowHttpForTestHosts = allowHttpForTestHosts;
  }

  public boolean isAllowed(String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      return false;
    }
    String trimmed = rawUrl.trim();
    if (trimmed.length() > 1024) {
      return false;
    }
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException ex) {
      return false;
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
    if (host.isBlank() || uri.getUserInfo() != null) {
      return false;
    }
    if (!"https".equals(scheme)) {
      if (!(allowHttpForTestHosts && "http".equals(scheme) && ("127.0.0.1".equals(host) || "localhost".equals(host)))) {
        return false;
      }
    }
    for (String domain : allowedDomains) {
      if (host.equals(domain) || host.endsWith("." + domain)) {
        return true;
      }
    }
    return false;
  }

  public String sanitizeOrNull(String rawUrl) {
    return isAllowed(rawUrl) ? rawUrl.trim() : null;
  }

  public String requireAllowed(String rawUrl, String fieldName) {
    if (!isAllowed(rawUrl)) {
      throw new IllegalArgumentException(fieldName + " must be an HTTPS URL on an official Nuonuo domain");
    }
    return rawUrl.trim();
  }
}
