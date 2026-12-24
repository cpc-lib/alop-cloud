package com.company.alop.file.interfaces;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.api.event.FileScanCompletedEvent;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.interfaces.internal.FileInternalController;
import com.company.alop.file.interfaces.mq.FileScanResultListener;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class FileInterfacesTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void internalControllerAndScanListenerEnforceTenantIsolationAndIdempotency() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fileif_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant_storage_quota (tenant_id BIGINT PRIMARY KEY, max_storage_bytes BIGINT NOT NULL, used_storage_bytes BIGINT NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE file_object (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, object_key VARCHAR(255) NOT NULL, bucket VARCHAR(64) NOT NULL, original_name VARCHAR(255) NOT NULL, content_type VARCHAR(128) NOT NULL, size_bytes BIGINT NOT NULL, sha256 VARCHAR(128), virus_scan_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, uploaded_by BIGINT NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE file_binding (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, file_id BIGINT NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, tag VARCHAR(64) NOT NULL, bound_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO tenant_storage_quota VALUES (10, 4096, 0, 0)");
    }

    FileStorageService storage = new FileStorageService(
        ds, new AtomicLong(300L)::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));
    var file = storage.initiateUpload(10L, 1L, "docs", "scan.pdf", "application/pdf", 256L, "sha");

    FileInternalController internal = new FileInternalController(storage);
    assertEquals(HttpStatus.OK, internal.getFile(10L, file.id()).getStatusCode());
    assertEquals(HttpStatus.FORBIDDEN, internal.getFile(99L, file.id()).getStatusCode());
    assertThrows(BusinessException.class, () -> internal.getFile(0L, file.id()));

    FileScanResultListener listener = new FileScanResultListener(storage);
    assertEquals(FileScanResultListener.ProcessOutcome.IGNORED_PENDING,
        listener.onScanResult(new FileScanCompletedEvent(
            "e0", 10L, file.id(), VirusScanStatus.PENDING, FileStatus.PENDING, "", 0, NOW)));

    assertEquals(FileScanResultListener.ProcessOutcome.APPLIED,
        listener.onScanResult(new FileScanCompletedEvent(
            "e1", 10L, file.id(), VirusScanStatus.CLEAN, FileStatus.AVAILABLE, "ok", 1, NOW)));

    // Duplicate terminal event is idempotently ignored
    assertEquals(FileScanResultListener.ProcessOutcome.IGNORED_ALREADY_FINAL,
        listener.onScanResult(new FileScanCompletedEvent(
            "e2", 10L, file.id(), VirusScanStatus.INFECTED, FileStatus.QUARANTINED, "dup", 1, NOW)));

    assertEquals(FileStatus.AVAILABLE, internal.getFile(10L, file.id()).getBody().status());
  }
}
