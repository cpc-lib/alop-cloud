package cc.ivera.alop.iam.infrastructure.persistence.repository;

import cc.ivera.alop.iam.application.service.IamSigningKeyRecord;
import cc.ivera.alop.iam.application.service.IamSigningKeyRepository;
import cc.ivera.alop.iam.infrastructure.persistence.entity.IamSigningKeyEntity;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML repository for DB-encrypted IAM RSA signing keys.
 * Uses optimistic CAS (WHERE kid = ? AND status = ? AND version = ?) for status transitions.
 */
public class JdbcIamSigningKeyRepository implements IamSigningKeyRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public JdbcIamSigningKeyRepository(DataSource dataSource) {
    this(IamMapperSupport.factoryFrom(dataSource));
  }

  public JdbcIamSigningKeyRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory =
        Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public void insert(IamSigningKeyRecord record) throws SQLException {
    IamMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper -> {
      mapper.insertSigningKey(
          record.kid(),
          record.algorithm(),
          record.publicKeyPem(),
          record.privateKeyCiphertext(),
          record.status(),
          toTimestamp(record.createdAt() != null ? record.createdAt() : Instant.now()),
          toTimestamp(record.activatedAt()),
          toTimestamp(record.retiredAt()),
          record.version());
      return null;
    });
  }

  @Override
  public Optional<IamSigningKeyRecord> findLatestActive() throws SQLException {
    IamSigningKeyEntity entity = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findLatestActiveSigningKey());
    return entity == null ? Optional.empty() : Optional.of(mapRow(entity));
  }

  @Override
  public Optional<IamSigningKeyRecord> findByKid(String kid) throws SQLException {
    IamSigningKeyEntity entity = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findSigningKeyByKid(kid));
    return entity == null ? Optional.empty() : Optional.of(mapRow(entity));
  }

  @Override
  public List<IamSigningKeyRecord> findPublishableKeys() throws SQLException {
    List<IamSigningKeyEntity> entities = IamMapperSupport.inAutoCommitSession(
        sqlSessionFactory, mapper -> mapper.findPublishableSigningKeys());
    List<IamSigningKeyRecord> list = new ArrayList<>(entities.size());
    for (IamSigningKeyEntity entity : entities) {
      list.add(mapRow(entity));
    }
    return List.copyOf(list);
  }

  @Override
  public boolean compareAndUpdateStatus(String kid, String expectedStatus, int expectedVersion, String newStatus)
      throws SQLException {
    int updated;
    if (IamSigningKeyRecord.STATUS_RETIRED.equals(newStatus)) {
      updated = IamMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper ->
          mapper.compareAndUpdateSigningKeyStatusRetiring(
              kid, expectedStatus, expectedVersion, newStatus, Timestamp.from(Instant.now())));
    } else {
      updated = IamMapperSupport.inAutoCommitSession(sqlSessionFactory, mapper ->
          mapper.compareAndUpdateSigningKeyStatus(kid, expectedStatus, expectedVersion, newStatus));
    }
    return updated == 1;
  }

  @Override
  public boolean rotateActiveKeyAtomically(
      IamSigningKeyRecord newActiveKey, String previousKid, int previousExpectedVersion)
      throws SQLException {
    return IamMapperSupport.inTransaction(sqlSessionFactory, (session, mapper) -> {
      if (previousKid != null) {
        int demoted = mapper.compareAndUpdateSigningKeyStatus(
            previousKid,
            IamSigningKeyRecord.STATUS_ACTIVE,
            previousExpectedVersion,
            IamSigningKeyRecord.STATUS_VERIFY_ONLY);
        if (demoted != 1) {
          session.rollback();
          return false;
        }
      }
      mapper.insertSigningKey(
          newActiveKey.kid(),
          newActiveKey.algorithm(),
          newActiveKey.publicKeyPem(),
          newActiveKey.privateKeyCiphertext(),
          newActiveKey.status(),
          toTimestamp(newActiveKey.createdAt() != null ? newActiveKey.createdAt() : Instant.now()),
          toTimestamp(newActiveKey.activatedAt()),
          toTimestamp(newActiveKey.retiredAt()),
          newActiveKey.version());
      return true;
    });
  }

  private static IamSigningKeyRecord mapRow(IamSigningKeyEntity entity) {
    return new IamSigningKeyRecord(
        entity.getKid(),
        entity.getAlgorithm(),
        entity.getPublicKeyPem(),
        entity.getPrivateKeyCiphertext(),
        entity.getStatus(),
        toInstant(entity.getCreatedAt()),
        toInstant(entity.getActivatedAt()),
        toInstant(entity.getRetiredAt()),
        entity.getVersion() == null ? 0 : entity.getVersion());
  }

  private static Timestamp toTimestamp(Instant instant) {
    return instant == null ? null : Timestamp.from(instant);
  }

  private static Instant toInstant(Timestamp ts) {
    return ts == null ? null : ts.toInstant();
  }
}
