package com.company.alop.tenant.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.tenant.domain.tenant.TenantStatus;
import com.company.alop.tenant.provisioning.TenantProvisioningFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JdbcTenantAdmissionRepositoryTest {
    private TenantProvisioningFixture f;
    private JdbcTenantAdmissionRepository repository;

    @BeforeEach
    void setup() throws Exception {
        f = new TenantProvisioningFixture();
        repository = new JdbcTenantAdmissionRepository(f.mysqlCompatibleDataSource());
    }

    @AfterEach
    void close() throws Exception {
        f.close();
    }

    @Test
    void readsLiveTenantStatusWithoutLocksAndFailsOnUnknownStatusEnum() throws Exception {
        assertEquals(Optional.of(TenantStatus.CREATING), repository.findStatusById(42L));

        f.sql("UPDATE tenant SET status='ACTIVE' WHERE id=42");
        assertEquals(Optional.of(TenantStatus.ACTIVE), repository.findStatusById(42L));

        f.sql("UPDATE tenant SET status='SUSPENDED' WHERE id=42");
        assertEquals(Optional.of(TenantStatus.SUSPENDED), repository.findStatusById(42L));

        assertEquals(Optional.empty(), repository.findStatusById(99999L));

        f.sql("UPDATE tenant SET status='CORRUPT_STATUS' WHERE id=42");
        assertThrows(SQLException.class, () -> repository.findStatusById(42L));
    }

    @Test
    void admissionRepositoryContainsZeroSelectForUpdatePessimisticLocks() throws Exception {
        Path root = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
            root = root.getParent();
        }
        String src = Files.readString(root.resolve(
                "backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/persistence/repository/JdbcTenantAdmissionRepository.java"));
        String upper = src.toUpperCase();
        assertFalse(upper.contains("FOR UPDATE"));
        assertFalse(upper.contains("LOCK IN SHARE MODE"));
    }
}
