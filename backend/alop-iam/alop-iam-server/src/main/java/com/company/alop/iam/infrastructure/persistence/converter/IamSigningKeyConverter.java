package com.company.alop.iam.infrastructure.persistence.converter;

import com.company.alop.iam.application.service.IamSigningKeyRecord;
import com.company.alop.iam.infrastructure.persistence.entity.IamSigningKeyEntity;
import java.sql.Timestamp;
import java.util.Objects;

/** Converts between {@link IamSigningKeyEntity} persistence rows and {@link IamSigningKeyRecord}. */
public final class IamSigningKeyConverter {

  private IamSigningKeyConverter() {
  }

  public static IamSigningKeyRecord toRecord(IamSigningKeyEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return new IamSigningKeyRecord(
        entity.getKid(),
        entity.getAlgorithm(),
        entity.getPublicKeyPem(),
        entity.getPrivateKeyCiphertext(),
        entity.getStatus(),
        entity.getCreatedAt() == null ? null : entity.getCreatedAt().toInstant(),
        entity.getActivatedAt() == null ? null : entity.getActivatedAt().toInstant(),
        entity.getRetiredAt() == null ? null : entity.getRetiredAt().toInstant(),
        entity.getVersion() == null ? 0 : entity.getVersion());
  }

  public static IamSigningKeyEntity toEntity(IamSigningKeyRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    IamSigningKeyEntity entity = new IamSigningKeyEntity();
    entity.setKid(record.kid());
    entity.setAlgorithm(record.algorithm());
    entity.setPublicKeyPem(record.publicKeyPem());
    entity.setPrivateKeyCiphertext(record.privateKeyCiphertext());
    entity.setStatus(record.status());
    entity.setCreatedAt(record.createdAt() == null ? null : Timestamp.from(record.createdAt()));
    entity.setActivatedAt(record.activatedAt() == null ? null : Timestamp.from(record.activatedAt()));
    entity.setRetiredAt(record.retiredAt() == null ? null : Timestamp.from(record.retiredAt()));
    entity.setVersion(record.version());
    return entity;
  }
}
