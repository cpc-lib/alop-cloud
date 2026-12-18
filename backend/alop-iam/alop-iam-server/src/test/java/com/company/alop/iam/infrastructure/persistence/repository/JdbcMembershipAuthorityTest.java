package com.company.alop.iam.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcMembershipAuthorityTest {
    private JdbcDataSource dataSource;
    private JdbcMembershipAuthority authority;

    @BeforeEach
    void setup() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=ROLE");
        Path root = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
            root = root.getParent();
        }
        try (Connection db = dataSource.getConnection(); var st = db.createStatement()) {
            String ddl = Files.readString(root.resolve("spec/alop-v7.0/03-database/flyway/iam/V1__init.sql"));
            for (String sql : ddl.split(";")) {
                if (!sql.isBlank()) {
                    st.execute(sql);
                }
            }
            st.execute("INSERT INTO platform_user(id,username,password_hash,status) VALUES "
                    + "(42,'active-user','hash','ACTIVE'), (43,'disabled-user','hash','DISABLED')");
            st.execute("INSERT INTO tenant_user_membership(id,tenant_id,user_id,status,version) VALUES "
                    + "(1001,100,42,'ACTIVE',0),"
                    + "(1002,200,42,'DISABLED',0),"
                    + "(1003,100,43,'ACTIVE',0)");
        }
        authority = new JdbcMembershipAuthority(dataSource);
    }

    @AfterEach
    void close() throws Exception {
        try (Connection db = dataSource.getConnection(); var st = db.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
    }

    @Test
    void returnsVerifiedTenantContextOnlyWhenUserMembershipAndTenantAllMatchAndAreActive() throws Exception {
        TenantContext verified = authority.verify(42L, 100L, 1001L);
        assertEquals(100L, verified.tenantId());
        assertEquals(1001L, verified.membershipId());
        assertEquals(42L, verified.userId());

        // Tenant mismatch, membership mismatch, disabled membership, disabled user, non-positive IDs all denied.
        assertDenied(() -> authority.verify(42L, 200L, 1001L));
        assertDenied(() -> authority.verify(42L, 100L, 9999L));
        assertDenied(() -> authority.verify(42L, 200L, 1002L));
        assertDenied(() -> authority.verify(43L, 100L, 1003L));
        assertDenied(() -> authority.verify(0L, 100L, 1001L));
    }

    private static void assertDenied(org.junit.jupiter.api.function.Executable action) {
        BusinessException failure = assertThrows(BusinessException.class, action);
        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
    }
}
