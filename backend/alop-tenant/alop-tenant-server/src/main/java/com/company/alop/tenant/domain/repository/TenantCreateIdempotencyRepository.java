package com.company.alop.tenant.domain.repository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/** Platform-scoped idempotency port for the CreateTenant V2 command. */
public interface TenantCreateIdempotencyRepository {
    record Entry(String requestHash, String status, String responseCode, String responseBody) {
    }

    boolean insertPending(Connection connection, long id, String idempotencyKey, String requestHash)
            throws SQLException;

    Optional<Entry> findByKeyForUpdate(Connection connection, String idempotencyKey)
            throws SQLException;

    void complete(Connection connection, String idempotencyKey, String requestHash,
            String responseCode, String responseBody) throws SQLException;
}
