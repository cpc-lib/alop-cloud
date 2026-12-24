package com.company.alop.file.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.api.event.FileBoundEvent;
import com.company.alop.file.api.event.FileScanCompletedEvent;
import com.company.alop.file.api.event.FileUploadedEvent;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.domain.binding.FileBinding;
import com.company.alop.file.domain.fileobject.FileObject;
import com.company.alop.file.domain.metadata.FileMetadata;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.file.infrastructure.client.LocalFileServiceClient;
import com.company.alop.file.infrastructure.integration.S3SigV4PresignAdapter;
import com.company.alop.file.infrastructure.mq.FileEventPublisher;
import com.company.alop.file.infrastructure.persistence.converter.FilePersistenceConverter;
import com.company.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
import com.company.alop.file.infrastructure.persistence.repository.MyBatisFileBindingRepository;
import com.company.alop.file.infrastructure.persistence.repository.MyBatisFileObjectRepository;
import com.company.alop.file.infrastructure.persistence.repository.MyBatisTenantStorageQuotaRepository;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FilePersistenceConverterAndRepoTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Test
  void convertersHandleUppercaseH2ColumnsAndRepositoriesPersistWithCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:filerepo_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant_storage_quota (tenant_id BIGINT PRIMARY KEY, max_storage_bytes BIGINT NOT NULL, used_storage_bytes BIGINT NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE file_object (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, object_key VARCHAR(255) NOT NULL, bucket VARCHAR(64) NOT NULL, original_name VARCHAR(255) NOT NULL, content_type VARCHAR(128) NOT NULL, size_bytes BIGINT NOT NULL, sha256 VARCHAR(128), virus_scan_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, uploaded_by BIGINT NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE file_binding (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, file_id BIGINT NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, tag VARCHAR(64) NOT NULL, bound_by BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO tenant_storage_quota VALUES (10, 2048, 0, 0)");
    }

    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(FileStorageMapper.class), List.of("mapper/FileStorageMapper.xml"));
    var quotaRepo = new MyBatisTenantStorageQuotaRepository(ssf);
    var fileRepo = new MyBatisFileObjectRepository(ssf);
    var bindRepo = new MyBatisFileBindingRepository(ssf);

    var quota = quotaRepo.findByTenantId(10L).orElseThrow();
    assertEquals(2048L, quota.maxStorageBytes());
    assertTrue(quotaRepo.consumeCas(10L, 512L, 0));
    assertFalse(quotaRepo.consumeCas(10L, 512L, 0));

    FileObject file = FileObject.initiate(100L, 10L, 1L,
        new FileMetadata("alop", "doc.pdf", "application/pdf", 512L, "sha"), NOW);
    fileRepo.insert(file);
    assertTrue(fileRepo.findByTenantAndId(10L, 100L).isPresent());
    assertTrue(fileRepo.findByTenantAndId(20L, 100L).isEmpty());

    FileObject clean = file.applyScanOutcome(VirusScanStatus.CLEAN, NOW.plusSeconds(5));
    assertTrue(fileRepo.completeScanCas(clean, 0));
    assertFalse(fileRepo.completeScanCas(clean, 0));
    assertEquals(FileStatus.AVAILABLE, fileRepo.findByTenantAndId(10L, 100L).orElseThrow().status());

    bindRepo.insert(new FileBinding(200L, 10L, 100L, "AGREEMENT", 99L, "MAIN", 1L, NOW));
    assertEquals(1, bindRepo.findByBusiness(10L, "AGREEMENT", 99L).size());

    // LocalFileServiceClient enforces scan gate and presign download
    FileStorageService storage = new FileStorageService(ssf, new AtomicLong(900L)::incrementAndGet, CLOCK);
    var presign = new S3SigV4PresignAdapter("http://minio:9000", "us-east-1", "AK", "SK", CLOCK);
    var client = new LocalFileServiceClient(storage, presign);
    assertEquals("GET", client.presignDownload(10L, 100L, 300).method());
    var pending = storage.initiateUpload(10L, 1L, "alop", "new.pdf", "application/pdf", 128L, "h2");
    assertEquals(FileErrors.VIRUS_SCAN_REQUIRED.code(),
        assertThrows(BusinessException.class, () -> client.presignDownload(10L, pending.id(), 300)).error().code());

    // In-memory event publisher stores metadata-only events
    FileEventPublisher.InMemory publisher = new FileEventPublisher.InMemory();
    publisher.publishUploaded(new FileUploadedEvent("e1", 10L, 100L, "alop", "t-10/uploads/100/doc.pdf", "application/pdf", 512L, "sha", NOW));
    publisher.publishScanCompleted(new FileScanCompletedEvent("e2", 10L, 100L, VirusScanStatus.CLEAN, FileStatus.AVAILABLE, "ok", 1, NOW));
    publisher.publishBound(new FileBoundEvent("e3", 10L, 100L, 200L, "AGREEMENT", 99L, "MAIN", 1L, NOW));
    assertEquals(3, publisher.publishedEvents().size());

    // Uppercase column map test
    var entity = FilePersistenceConverter.toQuotaEntity(10L, Map.of(
        "MAX_STORAGE_BYTES", 100L, "USED_STORAGE_BYTES", 20L, "VERSION", 2));
    assertEquals(80L, FilePersistenceConverter.toDomain(entity).remainingBytes());
  }
}
