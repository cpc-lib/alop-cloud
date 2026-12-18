package com.company.alop.file.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.file.interfaces.rest.FileV1Controller;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.PermissionDataScopeInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class FileStorageServiceTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void enforcesQuotaQuarantineIsolationAndRbacAcrossUploadAndBindLifecycle() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:file_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant_storage_quota (tenant_id BIGINT PRIMARY KEY, max_storage_bytes BIGINT NOT NULL, used_storage_bytes BIGINT NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE file_object (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, object_key VARCHAR(255) NOT NULL, bucket VARCHAR(64) NOT NULL, original_name VARCHAR(255) NOT NULL, content_type VARCHAR(128) NOT NULL, size_bytes BIGINT NOT NULL, sha256 VARCHAR(128), virus_scan_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, uploaded_by BIGINT NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE file_binding (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, file_id BIGINT NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, tag VARCHAR(64) NOT NULL, bound_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO tenant_storage_quota VALUES (10, 1024, 0, 0)");
    }

    AtomicLong ids = new AtomicLong(700L);
    FileStorageService service = new FileStorageService(ds, ids::incrementAndGet, Clock.systemUTC());

    // 1. Upload + CLEAN scan + bind succeeds
    var cleanFile = service.initiateUpload(10L, 1L, "contracts", "lease.pdf", "application/pdf", 512L, "abc");
    assertEquals("PENDING", cleanFile.status());
    assertThrows(BusinessException.class, () -> service.bindFile(10L, 1L, cleanFile.id(), "AGREEMENT", 900L, "MAIN"));

    var available = service.completeUpload(10L, cleanFile.id(), "CLEAN", 0);
    assertEquals("AVAILABLE", available.status());
    var bound = service.bindFile(10L, 1L, cleanFile.id(), "AGREEMENT", 900L, "MAIN");
    assertEquals(1, service.listBindings(10L, "AGREEMENT", 900L).size());
    assertEquals(cleanFile.id(), bound.fileId());

    // 2. Quarantined file cannot be bound; cross-tenant access denied; quota exceeded rejected
    var infected = service.initiateUpload(10L, 1L, "contracts", "virus.exe", "application/octet-stream", 256L, "def");
    var quarantined = service.completeUpload(10L, infected.id(), "INFECTED", 0);
    assertEquals("QUARANTINED", quarantined.status());
    assertThrows(BusinessException.class, () -> service.bindFile(10L, 1L, infected.id(), "ASSET", 1L, "IMG"));
    assertThrows(BusinessException.class, () -> service.bindFile(20L, 2L, cleanFile.id(), "AGREEMENT", 900L, "MAIN"));
    assertThrows(BusinessException.class, () -> service.initiateUpload(10L, 1L, "contracts", "huge.bin", "application/octet-stream", 900L, "ghi"));

    // 3. RBAC interceptor blocks view-only user from POST /initiate with 403
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new FileV1Controller(service))
        .addInterceptors(new PermissionDataScopeInterceptor())
        .build();
    mvc.perform(post("/api/admin/v1/files/initiate")
            .contentType(MediaType.APPLICATION_JSON)
            .requestAttr(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE, new TenantContext(10L, 2L, 1L))
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:view"))
            .content(mapper.writeValueAsString(new FileV1Controller.InitiateUploadReq("b", "x.pdf", "application/pdf", 64L, "sha"))))
        .andExpect(status().isForbidden());
  }
}
