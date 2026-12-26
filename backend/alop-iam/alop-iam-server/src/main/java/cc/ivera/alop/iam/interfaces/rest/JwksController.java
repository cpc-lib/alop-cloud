package cc.ivera.alop.iam.interfaces.rest;

import cc.ivera.alop.iam.application.service.IamSigningKeyService;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Publishes RFC 7517 public-only JWKS for ACTIVE and VERIFY_ONLY IAM signing keys.
 */
@RestController
public class JwksController {

  private final IamSigningKeyService signingKeyService;

  public JwksController(IamSigningKeyService signingKeyService) {
    this.signingKeyService = Objects.requireNonNull(signingKeyService, "signingKeyService must not be null");
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record JwkItem(String kty, String e, String use, String kid, String alg, String n) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record JwkSetResponse(List<JwkItem> keys, String code) {
    static JwkSetResponse fromJsonMap(Map<String, Object> raw) {
      List<JwkItem> items = new ArrayList<>();
      Object rawKeys = raw.get("keys");
      if (rawKeys instanceof List<?> list) {
        for (Object entry : list) {
          if (entry instanceof Map<?, ?> m) {
            items.add(new JwkItem(
                str(m.get("kty")),
                str(m.get("e")),
                str(m.get("use")),
                str(m.get("kid")),
                str(m.get("alg")),
                str(m.get("n"))));
          }
        }
      }
      return new JwkSetResponse(items, null);
    }

    static JwkSetResponse error(String code) {
      return new JwkSetResponse(null, code);
    }

    private static String str(Object value) {
      return value == null ? null : String.valueOf(value);
    }
  }

  @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<JwkSetResponse> jwks() {
    try {
      return ResponseEntity.ok()
          .cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(5)).cachePublic())
          .body(JwkSetResponse.fromJsonMap(signingKeyService.exportPublicJwkSet()));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(JwkSetResponse.error("IAM_UNAVAILABLE"));
    }
  }
}
