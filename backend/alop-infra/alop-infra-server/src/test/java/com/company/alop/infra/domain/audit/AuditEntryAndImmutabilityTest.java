package com.company.alop.infra.domain.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.AuditCategory;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.infrastructure.persistence.repository.InMemoryAuditLogRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuditEntryAndImmutabilityTest {

    private static final Instant T0 = Instant.parse("2026-06-01T01:00:00Z");

    @Test
    void forcesImmutabilityForFinanceAndSecurityCategories() {
        AuditEntry finance = AuditEntry.create(
                1L, 10L, 99L, AuditCategory.FINANCE, "BILL_SETTLED",
                "BILL", "B-1", "before", "after", "trace-1", false, T0);
        assertTrue(finance.immutable());
        assertEquals(InfraErrors.AUDIT_IMMUTABLE_VIOLATION.code(),
                assertThrows(BusinessException.class, finance::assertCanModify).error().code());
        assertEquals(InfraErrors.AUDIT_IMMUTABLE_VIOLATION.code(),
                assertThrows(BusinessException.class, finance::assertCanDelete).error().code());

        AuditEntry security = AuditEntry.create(
                2L, 10L, 99L, AuditCategory.SECURITY, "SECRET_ROTATED",
                "SECRET_REF", "alipay.key", "v1", "v2", "trace-2", false, T0);
        assertTrue(security.immutable());
        assertThrows(BusinessException.class, security::assertCanModify);
    }

    @Test
    void repositoryIsAppendOnlyAndIsolatesTenants() {
        InMemoryAuditLogRepository repo = new InMemoryAuditLogRepository();
        AuditEntry original = AuditEntry.create(
                10L, 100L, 1L, AuditCategory.SECURITY, "LOGIN", "USER", "1", null, "ok", "t1", true, T0);
        AuditEntry duplicateAttempt = AuditEntry.create(
                10L, 100L, 2L, AuditCategory.SECURITY, "TAMPERED", "USER", "1", null, "bad", "t2", true, T0.plusSeconds(10));
        AuditEntry otherTenant = AuditEntry.create(
                11L, 200L, 3L, AuditCategory.CONFIG, "CONFIG_UPDATE", "CONFIG", "k", "1", "2", "t3", false, T0);

        repo.append(original);
        repo.append(duplicateAttempt);
        repo.append(otherTenant);

        AuditEntry fetched = repo.findById(100L, 10L).orElseThrow();
        assertEquals("LOGIN", fetched.action());
        assertTrue(repo.findById(200L, 10L).isEmpty());

        List<AuditEntry> tenant100 = repo.listByTenant(100L, AuditCategory.SECURITY);
        assertEquals(1, tenant100.size());
        assertEquals(1, repo.listByTenant(200L, AuditCategory.CONFIG).size());
        assertEquals(0, repo.listByTenant(100L, AuditCategory.CONFIG).size());
    }
}
