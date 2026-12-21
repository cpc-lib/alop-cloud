package com.company.alop.iam.infrastructure.persistence.entity;

import java.sql.Timestamp;

/** Row entity for {@code user_credential_state}. */
public class CredentialStateEntity {

  private Timestamp passwordChangedAt;
  private Integer mustChange;

  public Timestamp getPasswordChangedAt() {
    return passwordChangedAt;
  }

  public void setPasswordChangedAt(Timestamp passwordChangedAt) {
    this.passwordChangedAt = passwordChangedAt;
  }

  public Integer getMustChange() {
    return mustChange;
  }

  public void setMustChange(Integer mustChange) {
    this.mustChange = mustChange;
  }
}
