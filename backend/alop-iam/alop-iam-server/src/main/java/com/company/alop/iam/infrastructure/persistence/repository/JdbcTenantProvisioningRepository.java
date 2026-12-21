package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.iam.application.service.TenantProvisioningEventParser.Request;
import com.company.alop.iam.application.service.TenantProvisioningRejected;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** IAM-only writes on the caller's Inbox transaction. No platform authorization grants. */
public final class JdbcTenantProvisioningRepository {
    private static final Set<String> ADMIN_PERMISSIONS = Set.of(
            "tenant:user:manage", "tenant:role:manage", "organization:team:manage");
    private final SqlSessionFactory sqlSessionFactory;
    private final LongSupplier ids;

    public JdbcTenantProvisioningRepository(DataSource dataSource, LongSupplier ids) {
        this(IamMapperSupport.factoryFrom(dataSource), ids);
    }

    public JdbcTenantProvisioningRepository(SqlSessionFactory sqlSessionFactory, LongSupplier ids) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
        this.ids = ids;
    }

    public record Provisioned(long membershipId, long roleId) {}
    private record Row(long id, String status) {}

    public Provisioned provision(Connection db, Request request) throws SQLException {
        transaction(db);
        String adminStatus = IamMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.findPlatformUserStatus(request.adminUserId()));
        if (adminStatus == null || !"ACTIVE".equals(adminStatus)) {
            reject("TENANT_ADMIN_USER_UNAVAILABLE");
        }
        Row membership = membership(db, request);
        if (membership == null) {
            try {
                long membershipId = ids.getAsLong();
                IamMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
                    mapper.insertMembershipForProvisioning(membershipId, request.tenantId(), request.adminUserId());
                    return null;
                });
            } catch (SQLException collision) {
                if (collision.getErrorCode() != 1062 || collision.getSuppressed().length > 0
                        || membership(db, request) == null) throw collision;
            }
            membership = membership(db, request);
        }
        if (membership == null) throw new SQLException("Membership insert was lost");
        if (!"ACTIVE".equals(membership.status())) reject("TENANT_ADMIN_MEMBERSHIP_CONFLICT");
        final Row persistedMembership = membership;

        Row role = role(db, request.tenantId());
        boolean created = false;
        if (role == null) {
            try {
                long roleId = ids.getAsLong();
                IamMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
                    mapper.insertRole(roleId, request.tenantId(), "TENANT_ADMIN", "Tenant Administrator");
                    return null;
                });
                created = true;
            } catch (SQLException collision) {
                if (collision.getErrorCode() != 1062 || collision.getSuppressed().length > 0
                        || role(db, request.tenantId()) == null) throw collision;
            }
            role = role(db, request.tenantId());
        }
        if (role == null) throw new SQLException("Role insert was lost");
        if (!"ACTIVE".equals(role.status())) reject("TENANT_ADMIN_ROLE_CONFLICT");
        final Row persistedRole = role;
        if (created) {
            List<Map<String, Object>> permissionRows = IamMapperSupport.onConnection(
                    db, sqlSessionFactory, mapper -> mapper.findPermissionsByCodes(ADMIN_PERMISSIONS));
            Map<String, Long> permissions = new HashMap<>();
            for (Map<String, Object> row : permissionRows) {
                permissions.put(
                        (String) IamMapperSupport.col(row, "permission_code"),
                        ((Number) IamMapperSupport.col(row, "id")).longValue());
            }
            if (!permissions.keySet().equals(ADMIN_PERMISSIONS)) reject("TENANT_ADMIN_PERMISSION_UNAVAILABLE");
            for (long permissionId : permissions.values()) {
                IamMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
                    mapper.insertRolePermission(persistedRole.id(), permissionId);
                    return null;
                });
            }
        }
        List<String> grantedRows = IamMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.listGrantedPermissionCodes(persistedRole.id()));
        Set<String> granted = new HashSet<>(grantedRows);
        if (!granted.equals(ADMIN_PERMISSIONS)) reject("TENANT_ADMIN_ROLE_CONFLICT");
        IamMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
            mapper.upsertUserRole(request.tenantId(), persistedMembership.id(), persistedRole.id());
            return null;
        });
        return new Provisioned(persistedMembership.id(), persistedRole.id());
    }

    public void recordFailure(Connection db, Request request, String eventId, String code) throws SQLException {
        transaction(db);
        long taskId = ids.getAsLong();
        String traceId = request.traceId().length() <= 128 ? request.traceId() : null;
        IamMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
            mapper.insertProvisioningFailureTask(
                    taskId, request.tenantId(), eventId, traceId, code);
            return null;
        });
    }

    private Row membership(Connection db, Request request) throws SQLException {
        Map<String, Object> row = IamMapperSupport.onConnection(
                db, sqlSessionFactory,
                mapper -> mapper.findMembershipByTenantAndUser(request.tenantId(), request.adminUserId()));
        return row == null ? null : new Row(
                ((Number) IamMapperSupport.col(row, "id")).longValue(),
                (String) IamMapperSupport.col(row, "status"));
    }

    private Row role(Connection db, long tenantId) throws SQLException {
        Map<String, Object> row = IamMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.findTenantAdminRole(tenantId));
        return row == null ? null : new Row(
                ((Number) IamMapperSupport.col(row, "id")).longValue(),
                (String) IamMapperSupport.col(row, "status"));
    }

    private static void transaction(Connection db) throws SQLException {
        if (db.getAutoCommit()) throw new IllegalStateException("Provisioning requires an explicit transaction");
    }

    private static void reject(String code) { throw new TenantProvisioningRejected(code); }
}
