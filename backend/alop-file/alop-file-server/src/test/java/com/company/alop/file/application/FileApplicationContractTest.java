package com.company.alop.file.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.file.api.dto.FileBindingDto;
import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.api.event.FileScanCompletedEvent;
import com.company.alop.file.api.event.FileUploadedEvent;
import com.company.alop.file.application.assembler.FileDtoAssembler;
import com.company.alop.file.application.command.BindFileCommand;
import com.company.alop.file.application.command.CompleteFileUploadCommand;
import com.company.alop.file.application.command.InitiateFileUploadCommand;
import com.company.alop.file.application.query.GetFileMetadataQuery;
import com.company.alop.file.application.query.ListFileBindingsQuery;
import com.company.alop.file.application.saga.FileUploadSagaCoordinator;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.application.service.VirusScanPort;
import com.company.alop.file.infrastructure.integration.S3SigV4PresignAdapter;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FileApplicationContractTest {

  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);

  @Test
  void validatesCommandsQueriesAndAssemblers() {
    InitiateFileUploadCommand init = new InitiateFileUploadCommand(1L, 2L, "", " a.pdf ", "", 10L, null);
    assertEquals("alop-default", init.bucket());
    assertEquals("a.pdf", init.originalName());
    assertEquals("application/octet-stream", init.contentType());
    assertThrows(BusinessException.class, () -> new InitiateFileUploadCommand(0L, 2L, "b", "a.pdf", "p", 10L, ""));

    CompleteFileUploadCommand complete = new CompleteFileUploadCommand(1L, 9L, VirusScanStatus.CLEAN, 0, " ok ");
    assertEquals("ok", complete.detail());

    BindFileCommand bind = new BindFileCommand(1L, 2L, 9L, " AGREEMENT ", 77L, "");
    assertEquals("AGREEMENT", bind.businessType());
    assertEquals("ATTACHMENT", bind.tag());

    assertEquals(9L, new GetFileMetadataQuery(1L, 9L).fileId());
    assertThrows(BusinessException.class, () -> new GetFileMetadataQuery(0L, 9L));
    assertEquals("ASSET", new ListFileBindingsQuery(1L, " ASSET ", 12L).businessType());

    FileBindingDto dto = FileDtoAssembler.toDto(
        new FileStorageService.FileBindingRecord(1L, 2L, 3L, "ASSET", 4L, "MAIN", 5L));
    assertEquals(3L, dto.fileId());
    assertTrue(FileDtoAssembler.toBindingDtoList(null).isEmpty());
  }

  @Test
  void sagaCoordinatorEmitsMetadataOnlyEventsAndFailsClosedWhenPending() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:filesaga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant_storage_quota (tenant_id BIGINT PRIMARY KEY, max_storage_bytes BIGINT NOT NULL, used_storage_bytes BIGINT NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE file_object (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, object_key VARCHAR(255) NOT NULL, bucket VARCHAR(64) NOT NULL, original_name VARCHAR(255) NOT NULL, content_type VARCHAR(128) NOT NULL, size_bytes BIGINT NOT NULL, sha256 VARCHAR(128), virus_scan_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, uploaded_by BIGINT NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO tenant_storage_quota VALUES (10, 4096, 0, 0)");
    }

    FileStorageService storage = new FileStorageService(ds, new AtomicLong(500L)::incrementAndGet, CLOCK);
    S3SigV4PresignAdapter presign = new S3SigV4PresignAdapter("http://minio:9000", "us-east-1", "AK", "SK", CLOCK);
    List<Object> events = new ArrayList<>();

    FileUploadSagaCoordinator pendingSaga = new FileUploadSagaCoordinator(
        storage, presign, VirusScanPort.pendingOnly(), events::add, CLOCK);
    var initResult = pendingSaga.initiateAndPresign(
        new InitiateFileUploadCommand(10L, 1L, "docs", "lease.pdf", "application/pdf", 128L, "sha"), 15);
    assertEquals("PUT", initResult.uploadUrl().method());
    assertTrue(events.get(0) instanceof FileUploadedEvent);

    FileObjectDto stillPending = pendingSaga.scanAndFinalize(10L, initResult.file().id());
    assertEquals(FileStatus.PENDING, stillPending.status());
    assertEquals(1, events.size());

    FileUploadSagaCoordinator cleanSaga = new FileUploadSagaCoordinator(
        storage, presign, (b, k, s) -> new VirusScanPort.ScanOutcome("CLEAN", "clean"), events::add, CLOCK);
    FileObjectDto available = cleanSaga.scanAndFinalize(10L, initResult.file().id());
    assertEquals(FileStatus.AVAILABLE, available.status());
    assertEquals(VirusScanStatus.CLEAN, available.virusScanStatus());
    assertTrue(events.get(1) instanceof FileScanCompletedEvent);
  }
}
