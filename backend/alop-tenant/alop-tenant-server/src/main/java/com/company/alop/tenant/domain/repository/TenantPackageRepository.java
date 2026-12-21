package com.company.alop.tenant.domain.repository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/** Resolves an ACTIVE tenant package by business code. */
public interface TenantPackageRepository {
    Optional<Long> findActiveIdByCode(Connection connection, String packageCode) throws SQLException;
}
