package com.company.alop.iam.interfaces.rest;

import com.company.alop.iam.application.service.IamSigningKeyService;
import java.sql.SQLException;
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

  @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> jwks() {
    try {
      Map<String, Object> jwkSet = signingKeyService.exportPublicJwkSet();
      return ResponseEntity.ok()
          .cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(5)).cachePublic())
          .body(jwkSet);
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "IAM_UNAVAILABLE"));
    }
  }
}
