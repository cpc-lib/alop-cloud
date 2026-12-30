package cc.ivera.alop.iam.application.service;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages DB-encrypted RSA signing keys, zero-FOR-UPDATE optimistic-CAS key rotation,
 * and RFC 7517 public-only JWKS publication.
 */
public class IamSigningKeyService {

  public static final String ALGORITHM_RS256 = "RS256";
  private static final int RSA_KEY_SIZE = 2048;

  private final IamSigningKeyRepository repository;
  private final KeyEncryptionPort cipher;

  public IamSigningKeyService(IamSigningKeyRepository repository, KeyEncryptionPort cipher) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.cipher = Objects.requireNonNull(cipher, "cipher must not be null");
  }

  public record ActiveSigningKey(String kid, String algorithm, RSAPrivateKey privateKey, RSAPublicKey publicKey) {
  }

  /**
   * Generates a new 2048-bit RSA key pair, encrypts its PKCS#8 private key with AES-256-GCM,
   * and persists it as ACTIVE.
   */
  public IamSigningKeyRecord generateAndStoreActiveKey(String optionalKid) throws SQLException {
    IamSigningKeyRecord record = buildNewActiveKeyRecord(optionalKid);
    repository.insert(record);
    return record;
  }

  /**
   * Rotates the active signing key without SELECT ... FOR UPDATE:
   * generates the RSA key pair outside DB TX, then atomically demotes the previous ACTIVE key
   * to VERIFY_ONLY (optimistic CAS) and inserts the new ACTIVE key inside ONE local transaction.
   * On CAS miss the transaction rolls back so dual ACTIVE keys can never persist.
   */
  public IamSigningKeyRecord rotateActiveKey(String newKid) throws SQLException {
    Optional<IamSigningKeyRecord> previous = repository.findLatestActive();
    IamSigningKeyRecord candidate = buildNewActiveKeyRecord(newKid);
    String prevKid = previous.map(IamSigningKeyRecord::kid).orElse(null);
    int prevVersion = previous.map(IamSigningKeyRecord::version).orElse(0);
    boolean rotated = repository.rotateActiveKeyAtomically(candidate, prevKid, prevVersion);
    if (!rotated) {
      throw new IllegalStateException(
          "Optimistic lock conflict while demoting previous signing key: " + prevKid);
    }
    return candidate;
  }

  private IamSigningKeyRecord buildNewActiveKeyRecord(String optionalKid) {
    String kid = (optionalKid != null && !optionalKid.isBlank())
        ? optionalKid.trim()
        : "iam-rs256-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    KeyPair keyPair = generateRsaKeyPair();
    String publicPem = toPublicPem((RSAPublicKey) keyPair.getPublic());
    String ciphertext = cipher.encrypt(keyPair.getPrivate().getEncoded(), kid, ALGORITHM_RS256);
    Instant now = Instant.now();
    return new IamSigningKeyRecord(
        kid, ALGORITHM_RS256, publicPem, ciphertext,
        IamSigningKeyRecord.STATUS_ACTIVE, now, now, null, 0
    );
  }

  /**
   * Retires a VERIFY_ONLY key via optimistic CAS so it is removed from JWKS publication.
   */
  public void retireKey(String kid) throws SQLException {
    IamSigningKeyRecord record = repository.findByKid(kid)
        .orElseThrow(() -> new IllegalArgumentException("Signing key not found: " + kid));
    if (!IamSigningKeyRecord.STATUS_VERIFY_ONLY.equals(record.status())) {
      throw new IllegalStateException("Only VERIFY_ONLY keys can be retired; current status=" + record.status());
    }
    boolean retired = repository.compareAndUpdateStatus(
        record.kid(), IamSigningKeyRecord.STATUS_VERIFY_ONLY, record.version(), IamSigningKeyRecord.STATUS_RETIRED);
    if (!retired) {
      throw new IllegalStateException("Optimistic lock conflict while retiring signing key: " + kid);
    }
  }

  public ActiveSigningKey loadActiveSigningKey() throws SQLException {
    IamSigningKeyRecord record = repository.findLatestActive()
        .orElseThrow(() -> new IllegalStateException("No ACTIVE IAM signing key found in database"));
    byte[] pkcs8 = cipher.decrypt(record.privateKeyCiphertext(), record.kid(), record.algorithm());
    RSAPrivateKey privateKey = parsePrivateKey(pkcs8);
    RSAPublicKey publicKey = parsePublicPem(record.publicKeyPem());
    return new ActiveSigningKey(record.kid(), record.algorithm(), privateKey, publicKey);
  }

  /**
   * Ensures at least one ACTIVE signing key exists (idempotent on duplicate kid race).
   * Intended for explicit local/dev bootstrap opt-in only.
   */
  public void ensureActiveSigningKey(String fallbackKid) throws SQLException {
    if (repository.findLatestActive().isPresent()) {
      return;
    }
    try {
      generateAndStoreActiveKey(fallbackKid);
    } catch (SQLException ex) {
      if (ex.getErrorCode() != 1062 || repository.findLatestActive().isEmpty()) {
        throw ex;
      }
    }
  }

  /**
   * Exports public-only RFC 7517 JWK Set JSON map for ACTIVE and VERIFY_ONLY keys.
   */
  public Map<String, Object> exportPublicJwkSet() throws SQLException {
    List<IamSigningKeyRecord> publishable = repository.findPublishableKeys();
    List<JWK> jwks = new ArrayList<>(publishable.size());
    for (IamSigningKeyRecord record : publishable) {
      RSAPublicKey publicKey = parsePublicPem(record.publicKeyPem());
      RSAKey jwk = new RSAKey.Builder(publicKey)
          .keyID(record.kid())
          .keyUse(KeyUse.SIGNATURE)
          .algorithm(JWSAlgorithm.parse(record.algorithm()))
          .build();
      jwks.add(jwk.toPublicJWK());
    }
    return new JWKSet(jwks).toJSONObject(true);
  }

  private static KeyPair generateRsaKeyPair() {
    try {
      KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
      gen.initialize(RSA_KEY_SIZE);
      return gen.generateKeyPair();
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Failed to generate RSA-2048 key pair", ex);
    }
  }

  private static String toPublicPem(RSAPublicKey publicKey) {
    String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(publicKey.getEncoded());
    return "-----BEGIN PUBLIC KEY-----\n" + base64 + "\n-----END PUBLIC KEY-----";
  }

  private static RSAPublicKey parsePublicPem(String pem) {
    try {
      String normalized = pem
          .replace("-----BEGIN PUBLIC KEY-----", "")
          .replace("-----END PUBLIC KEY-----", "")
          .replaceAll("\\s+", "");
      byte[] der = Base64.getDecoder().decode(normalized);
      return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw new IllegalStateException("Failed to parse RSA public key PEM", ex);
    }
  }

  private static RSAPrivateKey parsePrivateKey(byte[] pkcs8) {
    try {
      return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Failed to parse RSA private key PKCS#8", ex);
    }
  }
}
