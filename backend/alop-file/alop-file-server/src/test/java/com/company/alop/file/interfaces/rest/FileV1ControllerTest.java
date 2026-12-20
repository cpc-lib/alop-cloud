package com.company.alop.file.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.application.service.ObjectStoragePresignPort;
import com.company.alop.file.application.service.VirusScanPort;
import com.company.alop.file.infrastructure.integration.S3SigV4PresignAdapter;
import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;

class FileV1ControllerTest {

  @Test
  void presignsUploadsScansFilesAndBlocksUnscannedDownloads() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:filectrl_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant_storage_quota (tenant_id BIGINT PRIMARY KEY, max_storage_bytes BIGINT NOT NULL, used_storage_bytes BIGINT NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE file_object (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, object_key VARCHAR(255) NOT NULL, bucket VARCHAR(64) NOT NULL, original_name VARCHAR(255) NOT NULL, content_type VARCHAR(128) NOT NULL, size_bytes BIGINT NOT NULL, sha256 VARCHAR(128), virus_scan_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, uploaded_by BIGINT NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    Clock clock = Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC);
    FileStorageService storage = new FileStorageService(ds, new AtomicLong(10L)::incrementAndGet, clock);
    TenantContext actor = new TenantContext(10L, 100L, 200L);
    var file = storage.initiateUpload(10L, 200L, "alop", "contract.pdf", "application/pdf", 1024L, "sha");

    // Unconfigured controller fails closed: presign 501, scan stays PENDING
    FileV1Controller uncfg = new FileV1Controller(storage);
    assertEquals(HttpStatus.NOT_IMPLEMENTED,
        uncfg.presignUpload(actor, file.id(), 300, "t1").getStatusCode());
    @SuppressWarnings("unchecked")
    Map<String, Object> pendingData = (Map<String, Object>) uncfg.triggerScan(actor, file.id(), "t2").getBody().get("data");
    assertEquals("PENDING", pendingData.get("virusScanStatus"));

    // Wired controller with SigV4 presigner and scanner blocks download until CLEAN
    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    bf.addBean("presign", new S3SigV4PresignAdapter("http://minio:9000", "us-east-1", "AKIA", "SECRET", clock));
    bf.addBean("scan", (VirusScanPort) (b, k, s) -> new VirusScanPort.ScanOutcome("CLEAN", "ok"));
    FileV1Controller wired = new FileV1Controller(
        storage, bf.getBeanProvider(ObjectStoragePresignPort.class), bf.getBeanProvider(VirusScanPort.class));

    assertEquals(HttpStatus.OK, wired.presignUpload(actor, file.id(), 300, "t3").getStatusCode());
    // Download before virus scan is rejected
    assertTrue(wired.presignDownload(actor, file.id(), 300, "t4").getStatusCode().is4xxClientError());
    // Scan CLEAN promotes file to AVAILABLE, enabling presigned GET
    assertEquals(HttpStatus.OK, wired.triggerScan(actor, file.id(), "t5").getStatusCode());
    var dl = wired.presignDownload(actor, file.id(), 300, "t6");
    assertEquals(HttpStatus.OK, dl.getStatusCode());
    ObjectStoragePresignPort.PresignedUrl url = (ObjectStoragePresignPort.PresignedUrl) dl.getBody().get("data");
    assertEquals("GET", url.method());
    assertTrue(url.url().contains("X-Amz-Algorithm=AWS4-HMAC-SHA256"));
  }
}
