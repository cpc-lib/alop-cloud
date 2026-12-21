package com.company.alop.iam.infrastructure.persistence.entity;

import java.sql.Timestamp;

/** Row entity for {@code iam_signing_key}. */
public class IamSigningKeyEntity {

  private String kid;
  private String algorithm;
  private String publicKeyPem;
  private String privateKeyCiphertext;
  private String status;
  private Timestamp createdAt;
  private Timestamp activatedAt;
  private Timestamp retiredAt;
  private Integer version;

  public String getKid() {
    return kid;
  }

  public void setKid(String kid) {
    this.kid = kid;
  }

  public String getAlgorithm() {
    return algorithm;
  }

  public void setAlgorithm(String algorithm) {
    this.algorithm = algorithm;
  }

  public String getPublicKeyPem() {
    return publicKeyPem;
  }

  public void setPublicKeyPem(String publicKeyPem) {
    this.publicKeyPem = publicKeyPem;
  }

  public String getPrivateKeyCiphertext() {
    return privateKeyCiphertext;
  }

  public void setPrivateKeyCiphertext(String privateKeyCiphertext) {
    this.privateKeyCiphertext = privateKeyCiphertext;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public Timestamp getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Timestamp createdAt) {
    this.createdAt = createdAt;
  }

  public Timestamp getActivatedAt() {
    return activatedAt;
  }

  public void setActivatedAt(Timestamp activatedAt) {
    this.activatedAt = activatedAt;
  }

  public Timestamp getRetiredAt() {
    return retiredAt;
  }

  public void setRetiredAt(Timestamp retiredAt) {
    this.retiredAt = retiredAt;
  }

  public Integer getVersion() {
    return version;
  }

  public void setVersion(Integer version) {
    this.version = version;
  }
}
