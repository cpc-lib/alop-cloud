package cc.ivera.alop.invoice.infrastructure.integration.nuonuo;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure-JDK HTTP client safely fetching official PDF bytes from a validated Nuonuo {@code pdfUrl}.
 *
 * <p>Security guarantees:
 * <ul>
 *   <li>Validates initial URL and every redirect target against {@link NuonuoPdfUrlValidator} (max 3 hops).</li>
 *   <li>Enforces strict connect/read timeouts and a 10 MiB payload ceiling.</li>
 *   <li>Verifies the downloaded body starts with the PDF magic header ({@code %PDF-}).</li>
 * </ul>
 */
public class NuonuoPdfFetcher {

  private static final int MAX_REDIRECTS = 3;
  private static final int MAX_PDF_BYTES = 10 * 1024 * 1024;

  public enum FetchOutcomeStatus { OK, EXPIRED_OR_NOT_FOUND, INVALID_URL, FAILED }

  public record FetchResult(FetchOutcomeStatus status, byte[] content, int httpStatus) {
    public boolean isOk() {
      return status == FetchOutcomeStatus.OK && content != null && content.length > 0;
    }
  }

  private final NuonuoPdfUrlValidator validator;
  private final HttpClient httpClient;
  private final Duration readTimeout;

  public NuonuoPdfFetcher(NuonuoPdfUrlValidator validator, Duration timeout) {
    this(
        validator,
        HttpClient.newBuilder()
            .connectTimeout(timeout == null ? Duration.ofSeconds(4) : timeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build(),
        timeout == null ? Duration.ofSeconds(8) : timeout);
  }

  NuonuoPdfFetcher(NuonuoPdfUrlValidator validator, HttpClient httpClient, Duration readTimeout) {
    this.validator = Objects.requireNonNull(validator, "validator must not be null");
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    this.readTimeout = readTimeout == null ? Duration.ofSeconds(8) : readTimeout;
  }

  public NuonuoPdfUrlValidator validator() {
    return validator;
  }

  public FetchResult fetchPdf(String rawUrl) {
    if (!validator.isAllowed(rawUrl)) {
      return new FetchResult(FetchOutcomeStatus.INVALID_URL, null, 0);
    }
    String currentUrl = rawUrl.trim();
    for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
      HttpRequest req = HttpRequest.newBuilder(URI.create(currentUrl))
          .timeout(readTimeout)
          .header("Accept", "application/pdf,application/octet-stream,*/*")
          .GET()
          .build();
      HttpResponse<byte[]> resp;
      try {
        resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return new FetchResult(FetchOutcomeStatus.FAILED, null, 0);
      } catch (IOException | RuntimeException ex) {
        return new FetchResult(FetchOutcomeStatus.FAILED, null, 0);
      }
      int code = resp.statusCode();
      if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
        Optional<String> loc = resp.headers().firstValue("Location");
        if (loc.isEmpty()) {
          return new FetchResult(FetchOutcomeStatus.FAILED, null, code);
        }
        String resolved = URI.create(currentUrl).resolve(loc.get().trim()).toString();
        if (!validator.isAllowed(resolved)) {
          return new FetchResult(FetchOutcomeStatus.INVALID_URL, null, code);
        }
        currentUrl = resolved;
        continue;
      }
      if (code == 401 || code == 403 || code == 404 || code == 410) {
        return new FetchResult(FetchOutcomeStatus.EXPIRED_OR_NOT_FOUND, null, code);
      }
      if (code != 200) {
        return new FetchResult(FetchOutcomeStatus.FAILED, null, code);
      }
      byte[] body = resp.body();
      if (body == null || body.length < 8 || body.length > MAX_PDF_BYTES || !hasPdfMagic(body)) {
        return new FetchResult(FetchOutcomeStatus.FAILED, null, code);
      }
      return new FetchResult(FetchOutcomeStatus.OK, body, code);
    }
    return new FetchResult(FetchOutcomeStatus.FAILED, null, 310);
  }

  private static boolean hasPdfMagic(byte[] bytes) {
    return bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-';
  }
}
