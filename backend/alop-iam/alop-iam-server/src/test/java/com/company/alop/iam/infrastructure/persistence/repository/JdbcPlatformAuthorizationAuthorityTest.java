package com.company.alop.iam.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.UUID;
import java.util.regex.Pattern;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcPlatformAuthorizationAuthorityTest {
    private JdbcDataSource dataSource;
    private JdbcPlatformAuthorizationAuthority authority;

    @BeforeEach
    void setup() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=ROLE");
        Path root = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
            root = root.getParent();
        }
        try (Connection db = dataSource.getConnection(); var statement = db.createStatement()) {
            for (String migration : new String[] {"V1__init.sql", "V2__platform_authorization.sql"}) {
                String ddl = Files.readString(
                        root.resolve("spec/alop-v7.0/03-database/flyway/iam/" + migration));
                for (String sql : ddl.split(";")) {
                    if (!sql.isBlank()) {
                        statement.execute(sql);
                    }
                }
            }
            statement.execute("INSERT INTO platform_user(id,username,password_hash,status) "
                    + "VALUES (42,'operator','hash','ACTIVE'), (43,'disabled','hash','DISABLED'), "
                    + "(44,'tenant-only','hash','ACTIVE')");
            statement.execute("INSERT INTO platform_user_role(user_id,role_id,status) "
                    + "VALUES (42,700000000001,'ACTIVE'), (43,700000000001,'ACTIVE')");
            // User 44 has tenant membership + TENANT_ADMIN but NO platform_user_role.
            statement.execute("INSERT INTO tenant_user_membership(id,tenant_id,user_id,status,version) "
                    + "VALUES (1,100,44,'ACTIVE',0)");
            statement.execute("INSERT INTO role(id,tenant_id,role_code,role_name,status,risk_level) "
                    + "VALUES (1,100,'TENANT_ADMIN','Admin','ACTIVE',1)");
            statement.execute("INSERT INTO user_role(tenant_id,membership_id,role_id) VALUES (100,1,1)");
        }
        authority = new JdbcPlatformAuthorizationAuthority(dataSource);
    }

    @AfterEach
    void teardown() throws Exception {
        try (Connection db = dataSource.getConnection(); var statement = db.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
    }

    @Test
    void sqlReferencesExactlyTheFivePlatformTablesAndNoTenantRbacTables() throws Exception {
        Path root = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
            root = root.getParent();
        }
        String xml = Files.readString(
                root.resolve("backend/alop-iam/alop-iam-server/src/main/resources/mapper/IamMapper.xml"));
        java.util.regex.Matcher matcher = Pattern
                .compile("(?s)<select id=\"findPlatformPermission\".*?</select>")
                .matcher(xml);
        assertTrue(matcher.find(), "Missing findPlatformPermission statement");
        String sql = matcher.group();
        for (String table : new String[] {
                "platform_user", "platform_user_role", "platform_role",
                "platform_role_permission", "platform_permission"
        }) {
            assertTrue(sql.contains(table), "Missing table " + table);
        }
        assertFalse(sql.contains("tenant_user_membership"));
        assertFalse(Pattern.compile("(?<![a-z_])user_role(?![a-z_])").matcher(sql).find());
        assertFalse(Pattern.compile("(?<![a-z_])role(?![a-z_])").matcher(sql).find());
    }

    @Test
    void allowsActivePlatformChainAndRejectsDisabledOrTenantOnlyUsers() throws Exception {
        assertDoesNotThrow(() -> authority.requirePermission(42L, "platform:tenant:create"));

        assertDenied(() -> authority.requirePermission(42L, "platform:tenant:suspend"));
        assertDenied(() -> authority.requirePermission(43L, "platform:tenant:create"));
        assertDenied(() -> authority.requirePermission(44L, "platform:tenant:create"));
        assertDenied(() -> authority.requirePermission(999L, "platform:tenant:create"));

        try (Connection db = dataSource.getConnection(); var st = db.createStatement()) {
            st.execute("UPDATE platform_user_role SET status='DISABLED' WHERE user_id=42");
        }
        assertDenied(() -> authority.requirePermission(42L, "platform:tenant:create"));

        try (Connection db = dataSource.getConnection(); var st = db.createStatement()) {
            st.execute("UPDATE platform_user_role SET status='ACTIVE' WHERE user_id=42");
            st.execute("UPDATE platform_role SET status='DISABLED' WHERE id=700000000001");
        }
        assertDenied(() -> authority.requirePermission(42L, "platform:tenant:create"));

        try (Connection db = dataSource.getConnection(); var st = db.createStatement()) {
            st.execute("UPDATE platform_role SET status='ACTIVE' WHERE id=700000000001");
            st.execute("UPDATE platform_permission SET status='DISABLED' WHERE id=700000000001");
        }
        assertDenied(() -> authority.requirePermission(42L, "platform:tenant:create"));
    }

    private static void assertDenied(org.junit.jupiter.api.function.Executable action) {
        BusinessException failure = assertThrows(BusinessException.class, action);
        assertEquals(CommonErrors.TENANT_ACCESS_DENIED, failure.error());
    }
}
