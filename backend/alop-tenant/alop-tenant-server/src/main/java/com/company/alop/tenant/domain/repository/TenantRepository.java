package com.company.alop.tenant.domain.repository;

import com.company.alop.tenant.domain.tenant.Tenant;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/** Tenant persistence port; callers own the transaction. */
public interface TenantRepository {
    Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException;

    Optional<Tenant> findByIdForUpdate(Connection connection, long tenantId) throws SQLException;

    void insert(Connection connection, Tenant tenant) throws SQLException;

    void updateLifecycle(Connection connection, Tenant tenant, long expectedVersion) throws SQLException;
}
