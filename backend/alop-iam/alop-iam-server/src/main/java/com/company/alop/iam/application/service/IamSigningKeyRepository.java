package com.company.alop.iam.application.service;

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
}
