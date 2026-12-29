package cc.ivera.alop.file.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.file.api.dto.FileBindingDto;
import cc.ivera.alop.file.api.dto.FileObjectDto;
import cc.ivera.alop.file.api.enums.FileStatus;
import cc.ivera.alop.file.api.enums.VirusScanStatus;
import cc.ivera.alop.file.api.event.FileScanCompletedEvent;
import cc.ivera.alop.file.api.event.FileUploadedEvent;
import cc.ivera.alop.file.application.assembler.FileDtoAssembler;
import cc.ivera.alop.file.application.command.BindFileCommand;
import cc.ivera.alop.file.application.command.CompleteFileUploadCommand;
import cc.ivera.alop.file.application.command.InitiateFileUploadCommand;
import cc.ivera.alop.file.application.query.GetFileMetadataQuery;
import cc.ivera.alop.file.application.query.ListFileBindingsQuery;
import cc.ivera.alop.file.application.saga.FileUploadSagaCoordinator;
import cc.ivera.alop.file.application.service.FileStorageService;
import cc.ivera.alop.file.application.service.VirusScanPort;
import cc.ivera.alop.file.infrastructure.integration.S3SigV4PresignAdapter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = FileApplicationContractTest.class
             .getResourceAsStream("/db/extensions/V100__durable_saga_tables.sql")) {
      st.execute("CREATE TABLE tenant_storage_quota (tenant_id BIGINT PRIMARY KEY, max_storage_bytes BIGINT NOT NULL, used_storage_bytes BIGINT NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE file_object (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, object_key VARCHAR(255) NOT NULL, bucket VARCHAR(64) NOT NULL, original_name VARCHAR(255) NOT NULL, content_type VARCHAR(128) NOT NULL, size_bytes BIGINT NOT NULL, sha256 VARCHAR(128), virus_scan_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, uploaded_by BIGINT NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO tenant_storage_quota VALUES (10, 4096, 0, 0)");
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
    }

    FileStorageService storage = new FileStorageService(ds, new AtomicLong(500L)::incrementAndGet, CLOCK);
    S3SigV4PresignAdapter presign = new S3SigV4PresignAdapter("http://minio:9000", "us-east-1", "AK", "SK", CLOCK);
    List<Object> events = new ArrayList<>();
    List<String> alerts = new ArrayList<>();
    JdbcSagaStore store = new JdbcSagaStore(new AtomicLong(7000L)::incrementAndGet, CLOCK);
    DurableSagaExecutor executor = new DurableSagaExecutor(
        store, new SagaRetryPolicy(10, 3), (saga, reason) -> alerts.add(reason), CLOCK);

    FileUploadSagaCoordinator pendingSaga = new FileUploadSagaCoordinator(
        storage, presign, VirusScanPort.pendingOnly(), events::add, CLOCK, ds, store, executor);
    var initResult = pendingSaga.initiateAndPresign(
        new InitiateFileUploadCommand(10L, 1L, "docs", "lease.pdf", "application/pdf", 128L, "sha"), 15);
    assertEquals("PUT", initResult.uploadUrl().method());
    assertTrue(events.get(0) instanceof FileUploadedEvent);

    FileObjectDto stillPending = pendingSaga.scanAndFinalize(10L, initResult.file().id());
    assertEquals(FileStatus.PENDING, stillPending.status());
    assertEquals(1, events.size());
    assertEquals(SagaStatus.RETRY_WAIT, pendingSaga.findSaga(10L, initResult.file().id()).orElseThrow().status());

    FileUploadSagaCoordinator cleanSaga = new FileUploadSagaCoordinator(
        storage, presign, (b, k, s) -> new VirusScanPort.ScanOutcome("CLEAN", "clean"),
        events::add, CLOCK, ds, store, executor);
    FileObjectDto available = cleanSaga.scanAndFinalize(10L, initResult.file().id());
    assertEquals(FileStatus.AVAILABLE, available.status());
    assertEquals(VirusScanStatus.CLEAN, available.virusScanStatus());
    assertTrue(events.get(1) instanceof FileScanCompletedEvent);
    assertEquals(SagaStatus.COMPLETED, cleanSaga.findSaga(10L, initResult.file().id()).orElseThrow().status());

    // Uncertain virus scan outcome parks saga in MANUAL_INTERVENTION and alerts
    FileUploadSagaCoordinator unknownSaga = new FileUploadSagaCoordinator(
        storage, presign, (b, k, s) -> new VirusScanPort.ScanOutcome("UNKNOWN", "engine timeout"),
        events::add, CLOCK, ds, store, executor);
    var init2 = unknownSaga.initiateAndPresign(
        new InitiateFileUploadCommand(10L, 1L, "docs", "suspect.pdf", "application/pdf", 64L, "sha2"), 15);
    FileObjectDto quarantined = unknownSaga.scanAndFinalize(10L, init2.file().id());
    assertEquals(FileStatus.PENDING, quarantined.status());
    assertEquals(SagaStatus.MANUAL_INTERVENTION, unknownSaga.findSaga(10L, init2.file().id()).orElseThrow().status());
    assertEquals(1, alerts.size());
  }
}
