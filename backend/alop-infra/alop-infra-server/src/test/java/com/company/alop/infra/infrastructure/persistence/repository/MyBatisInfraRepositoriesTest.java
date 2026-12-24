package com.company.alop.infra.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.infra.api.enums.AuditCategory;
import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import com.company.alop.infra.api.enums.JobStatus;
import com.company.alop.infra.domain.audit.AuditEntry;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import com.company.alop.infra.domain.jobmeta.JobMeta;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.domain.policy.RetryBackoffPolicy;
import com.company.alop.infra.infrastructure.persistence.mapper.InfraDomainMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * H2 MySQL-mode integration test verifying {@link MyBatisAuditLogRepository},
 * {@link MyBatisIntegrationTaskRepository}, and {@link MyBatisJobMetaRepository}
 * against {@code db/extensions/V100__infra_domain_extension.sql}.
 */
class MyBatisInfraRepositoriesTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  private SqlSessionFactory sqlSessionFactory;

  @BeforeEach
  void setUp() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:infra_repo_"
            + UUID.randomUUID().toString().replace("-", "")
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");

    Path ddl = locateModuleResource("src/main/resources/db/extensions/V100__infra_domain_extension.sql");
    executeSqlScript(ds, ddl);

    sqlSessionFactory = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(InfraDomainMapper.class), List.of("mapper/InfraDomainMapper.xml"));
  }

  @Test
  void auditLogRepositoryIsAppendOnlyAndTenantIsolated() {
    MyBatisAuditLogRepository repo = new MyBatisAuditLogRepository(sqlSessionFactory);

    AuditEntry financeEntry = AuditEntry.create(
        1L, 10L, 9001L, AuditCategory.FINANCE, "POST_LEDGER",
        "JOURNAL", "J-100", "sha256:aaa", "sha256:bbb", "trace-1", false, NOW);
    AuditEntry appended = repo.append(financeEntry);
    assertTrue(appended.immutable());
    assertEquals(10L, appended.tenantId());
    assertEquals(AuditCategory.FINANCE, appended.category());

    // Re-appending the same (tenantId, id) preserves the original immutable entry
    AuditEntry overwriteAttempt = AuditEntry.create(
        1L, 10L, 9999L, AuditCategory.SECURITY, "TAMPER",
        "JOURNAL", "J-999", "sha256:xxx", "sha256:yyy", "trace-tamper", true, NOW.plusSeconds(60));
    AuditEntry preserved = repo.append(overwriteAttempt);
    assertEquals("POST_LEDGER", preserved.action());
    assertEquals(9001L, preserved.actorId());

    // Cross-tenant collision on the same PK id is rejected
    AuditEntry spoofedTenant = AuditEntry.create(
        1L, 20L, 8001L, AuditCategory.OPERATIONS, "READ",
        "CONFIG", "C-1", null, null, "trace-2", false, NOW);
    BusinessException tenantEx = assertThrows(BusinessException.class, () -> repo.append(spoofedTenant));
    assertEquals(InfraErrors.INFRA_TENANT_MISMATCH.code(), tenantEx.error().code());

    AuditEntry secEntry = AuditEntry.create(
        2L, 10L, 9002L, AuditCategory.SECURITY, "ROTATE_SECRET",
        "SECRET_REF", "payment.api", "v1", "v2", "trace-3", true, NOW.plusSeconds(10));
    AuditEntry t20Entry = AuditEntry.create(
        3L, 20L, 8002L, AuditCategory.OPERATIONS, "UPDATE_CONFIG",
        "CONFIG", "ui.theme", "light", "dark", "trace-4", false, NOW.plusSeconds(20));
    repo.append(secEntry);
    repo.append(t20Entry);

    // Tenant isolation on findById and listByTenant
    assertTrue(repo.findById(10L, 1L).isPresent());
    assertTrue(repo.findById(20L, 1L).isEmpty());
    assertTrue(repo.findById(0L, 1L).isEmpty());
    assertEquals(2, repo.listByTenant(10L, null).size());
    assertEquals(1, repo.listByTenant(10L, AuditCategory.SECURITY).size());
    assertEquals(1, repo.listByTenant(20L, null).size());
    assertEquals(0, repo.listByTenant(20L, AuditCategory.FINANCE).size());
    assertTrue(repo.listByTenant(-1L, null).isEmpty());
  }

  @Test
  void integrationTaskRepositorySupportsCrudCasAndTenantIsolation() {
    MyBatisIntegrationTaskRepository repo = new MyBatisIntegrationTaskRepository(sqlSessionFactory);
    RetryBackoffPolicy backoff = RetryBackoffPolicy.defaultPolicy();

    IntegrationTask t1 = IntegrationTask.open(
        101L, 10L, "WEBHOOK_DELIVERY", "ORD-101", 3, "HTTP_502", "Bad gateway", 501L, NOW);
    IntegrationTask saved = repo.save(t1, null);
    assertEquals(IntegrationTaskStatus.OPEN, saved.status());
    assertEquals(0, saved.version());

    // Duplicate insert with null expectedVersion fails with IDEMPOTENCY_KEY_CONFLICT
    BusinessException dupEx = assertThrows(BusinessException.class, () -> repo.save(t1, null));
    assertEquals(CommonErrors.IDEMPOTENCY_KEY_CONFLICT.code(), dupEx.error().code());

    // Tenant isolation on reads
    assertTrue(repo.findById(10L, 101L).isPresent());
    assertTrue(repo.findById(20L, 101L).isEmpty());
    assertEquals(1, repo.listByTenant(10L, IntegrationTaskStatus.OPEN).size());
    assertEquals(0, repo.listByTenant(20L, IntegrationTaskStatus.OPEN).size());

    // Optimistic CAS retry (0 -> 1)
    IntegrationTask loaded = repo.findById(10L, 101L).orElseThrow();
    loaded.retry(backoff, NOW.plusSeconds(5));
    IntegrationTask retrying = repo.save(loaded, 0);
    assertEquals(IntegrationTaskStatus.RETRYING, retrying.status());
    assertEquals(1, retrying.retryCount());
    assertEquals(1, retrying.version());

    // Stale CAS fails
    BusinessException staleEx = assertThrows(BusinessException.class, () -> repo.save(loaded, 0));
    assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code(), staleEx.error().code());

    // Wrong tenant cannot update task 101
    IntegrationTask spoofed = new IntegrationTask(
        101L, 20L, "WEBHOOK_DELIVERY", "ORD-101",
        IntegrationTaskStatus.RESOLVED, 1, 3, null, null, null, 501L, "spoof",
        2, NOW, NOW.plusSeconds(10));
    BusinessException spoofEx = assertThrows(BusinessException.class, () -> repo.save(spoofed, 1));
    assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code(), spoofEx.error().code());
    assertEquals(IntegrationTaskStatus.RETRYING, repo.findById(10L, 101L).orElseThrow().status());

    // Resolve CAS (1 -> 2)
    retrying.resolve("Recovered on retry #1", NOW.plusSeconds(15));
    IntegrationTask resolved = repo.save(retrying, 1);
    assertEquals(IntegrationTaskStatus.RESOLVED, resolved.status());
    assertEquals(2, resolved.version());
    assertEquals(1, repo.listByTenant(10L, IntegrationTaskStatus.RESOLVED).size());
    assertEquals(0, repo.listByTenant(10L, IntegrationTaskStatus.OPEN).size());
  }

  @Test
  void jobMetaRepositorySupportsCrudCasAndTenantIsolation() {
    MyBatisJobMetaRepository repo = new MyBatisJobMetaRepository(sqlSessionFactory);

    JobMeta job1 = JobMeta.register(
        201L, 10L, "billing-sweep", "0 0 * * * *", "alop-billing", NOW.plusSeconds(3600), NOW);
    JobMeta saved = repo.save(job1, null);
    assertEquals(JobStatus.IDLE, saved.status());
    assertEquals(0, saved.version());

    // Duplicate (tenantId, jobName) insert fails with IDEMPOTENCY_KEY_CONFLICT
    JobMeta dupJob = JobMeta.register(
        202L, 10L, "billing-sweep", "0 30 * * * *", "alop-billing", NOW.plusSeconds(1800), NOW);
    BusinessException dupEx = assertThrows(BusinessException.class, () -> repo.save(dupJob, null));
    assertEquals(CommonErrors.IDEMPOTENCY_KEY_CONFLICT.code(), dupEx.error().code());

    // Same jobName allowed in different tenant
    JobMeta otherTenantJob = JobMeta.register(
        203L, 20L, "billing-sweep", "0 15 * * * *", "alop-billing", NOW.plusSeconds(900), NOW);
    repo.save(otherTenantJob, null);

    // Tenant isolation on reads
    assertEquals(201L, repo.findByName(10L, "billing-sweep").orElseThrow().id());
    assertEquals(203L, repo.findByName(20L, "billing-sweep").orElseThrow().id());
    assertTrue(repo.findByName(30L, "billing-sweep").isEmpty());
    assertEquals(1, repo.listByTenant(10L).size());
    assertEquals(1, repo.listByTenant(20L).size());

    // CAS start (0 -> 1) -> complete (1 -> 2)
    JobMeta loaded = repo.findByName(10L, "billing-sweep").orElseThrow();
    loaded.markStarted(NOW.plusSeconds(60));
    JobMeta running = repo.save(loaded, 0);
    assertEquals(JobStatus.RUNNING, running.status());
    assertEquals(1, running.version());

    // Stale CAS fails
    BusinessException staleEx = assertThrows(BusinessException.class, () -> repo.save(loaded, 0));
    assertEquals(CommonErrors.OPTIMISTIC_LOCK_CONFLICT.code(), staleEx.error().code());

    running.markCompleted(true, NOW.plusSeconds(7200), NOW.plusSeconds(90));
    JobMeta completed = repo.save(running, 1);
    assertEquals(JobStatus.SUCCEEDED, completed.status());
    assertEquals("SUCCEEDED", completed.lastRunStatus());
    assertEquals(2, completed.version());

    // Other tenant's job remains untouched
    assertEquals(JobStatus.IDLE, repo.findByName(20L, "billing-sweep").orElseThrow().status());
    assertEquals(0, repo.findByName(20L, "billing-sweep").orElseThrow().version());
  }

  private static Path locateModuleResource(String relativePath) {
    Path current = Path.of("").toAbsolutePath().normalize();
    while (current != null) {
      Path candidate = current.resolve(relativePath);
      if (Files.isRegularFile(candidate)) {
        return candidate;
      }
      Path nested = current.resolve("backend/alop-infra/alop-infra-server").resolve(relativePath);
      if (Files.isRegularFile(nested)) {
        return nested;
      }
      current = current.getParent();
    }
    throw new IllegalStateException("Could not locate " + relativePath);
  }

  private static void executeSqlScript(JdbcDataSource ds, Path scriptPath) throws Exception {
    String sql = Files.readString(scriptPath, StandardCharsets.UTF_8);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      for (String rawStatement : sql.split(";")) {
        String trimmed = rawStatement.strip();
        if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
          st.execute(trimmed);
        } else if (!trimmed.isEmpty()) {
          String withoutComments = trimmed.replaceAll("(?m)^--.*$", "").strip();
          if (!withoutComments.isEmpty()) {
            st.execute(withoutComments);
          }
        }
      }
    }
  }
}
