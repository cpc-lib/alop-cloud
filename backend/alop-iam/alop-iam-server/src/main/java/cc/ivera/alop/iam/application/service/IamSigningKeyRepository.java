package cc.ivera.alop.iam.application.service;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface IamSigningKeyRepository {

  void insert(IamSigningKeyRecord record) throws SQLException;

  Optional<IamSigningKeyRecord> findLatestActive() throws SQLException;

  Optional<IamSigningKeyRecord> findByKid(String kid) throws SQLException;

  List<IamSigningKeyRecord> findPublishableKeys() throws SQLException;

  boolean compareAndUpdateStatus(String kid, String expectedStatus, int expectedVersion, String newStatus)
      throws SQLException;

  /**
   * Atomically demotes {@code previousKid} ({@code ACTIVE -> VERIFY_ONLY} under optimistic CAS)
   * and inserts {@code newActiveKey} in a single local transaction so concurrent rotations can
   * never leave two {@code ACTIVE} signing keys persisted.
   */
  default boolean rotateActiveKeyAtomically(
      IamSigningKeyRecord newActiveKey, String previousKid, int previousExpectedVersion)
      throws SQLException {
    if (previousKid != null) {
      boolean demoted = compareAndUpdateStatus(
          previousKid, IamSigningKeyRecord.STATUS_ACTIVE, previousExpectedVersion,
          IamSigningKeyRecord.STATUS_VERIFY_ONLY);
      if (!demoted) {
        return false;
      }
    }
    insert(newActiveKey);
    return true;
  }
}
