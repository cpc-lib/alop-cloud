package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.domain.repository.TenantCreateIdempotencyRepository;
import com.company.alop.tenant.infrastructure.persistence.entity.IdempotencyRecordEntity;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML idempotency adapter for the platform-scoped CreateTenant V2 command. */
public final class JdbcTenantCreateIdempotencyRepository
        implements TenantCreateIdempotencyRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcTenantCreateIdempotencyRepository(DataSource dataSource) {
        this(TenantMapperSupport.factoryFrom(dataSource));
    }

    public JdbcTenantCreateIdempotencyRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public boolean insertPending(Connection connection, long id, String idempotencyKey,
            String requestHash) throws SQLException {
        requireTransaction(connection);
        requireText(idempotencyKey, "Idempotency key");
        requireText(requestHash, "Request hash");
        try {
            TenantMapperSupport.onConnection(connection, sqlSessionFactory, mapper -> {
                mapper.insertIdempotencyPending(id, idempotencyKey, requestHash);
                return null;
            });
            return true;
        } catch (SQLException failure) {
            if (isDuplicateKey(failure)) {
                return false;
            }
            throw failure;
        }
    }

    @Override
    public Optional<Entry> findByKeyForUpdate(Connection connection, String idempotencyKey)
            throws SQLException {
        requireTransaction(connection);
        requireText(idempotencyKey, "Idempotency key");
        IdempotencyRecordEntity row = TenantMapperSupport.onConnection(
                connection, sqlSessionFactory,
                mapper -> mapper.findIdempotencyByKey(idempotencyKey));
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new Entry(
                row.getRequestHash(), row.getStatus(), row.getResponseCode(), row.getResponseBody()));
    }

    @Override
    public void complete(Connection connection, String idempotencyKey, String requestHash,
            String responseCode, String responseBody) throws SQLException {
        requireTransaction(connection);
        requireText(idempotencyKey, "Idempotency key");
        requireText(requestHash, "Request hash");
        requireText(responseCode, "Response code");
        requireText(responseBody, "Response body");
        int updated = TenantMapperSupport.onConnection(connection, sqlSessionFactory, mapper ->
                mapper.completeIdempotency(idempotencyKey, requestHash, responseCode, responseBody));
        if (updated != 1) {
            throw new SQLException("CreateTenant idempotency record is not pending");
        }
    }

    private static void requireTransaction(Connection connection) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("CreateTenant idempotency requires an explicit transaction");
        }
    }

    static boolean isDuplicateKey(SQLException failure) {
        for (SQLException current = failure; current != null; current = current.getNextException()) {
            if (current.getErrorCode() == 1062 && current.getMessage() != null
                    && current.getMessage().contains("uk_idem")) {
                return true;
            }
        }
        return false;
    }

    private static void requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " is required");
        }
    }
}
