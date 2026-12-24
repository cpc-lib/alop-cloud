package com.company.alop.file.infrastructure.persistence.repository;

import com.company.alop.file.domain.fileobject.FileObject;
import com.company.alop.file.domain.repository.FileObjectRepository;
import com.company.alop.file.infrastructure.persistence.converter.FilePersistenceConverter;
import com.company.alop.file.infrastructure.persistence.entity.FileObjectEntity;
import com.company.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus XML backed repository implementation for {@link FileObject}. */
public class MyBatisFileObjectRepository implements FileObjectRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisFileObjectRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<FileObject> findByTenantAndId(long tenantId, long fileId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      FileObjectEntity entity = FilePersistenceConverter.toFileObjectEntity(
          session.getMapper(FileStorageMapper.class).findFile(tenantId, fileId));
      return Optional.ofNullable(FilePersistenceConverter.toDomain(entity));
    }
  }

  @Override
  public void insert(FileObject fileObject) {
    FileObjectEntity entity = FilePersistenceConverter.toEntity(fileObject);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(FileStorageMapper.class).insertFileObject(
          entity.id(), entity.tenantId(), entity.objectKey(), entity.bucket(),
          entity.originalName(), entity.contentType(), entity.sizeBytes(),
          entity.sha256(), entity.uploadedBy(), entity.createdAt());
    }
  }

  @Override
  public boolean completeScanCas(FileObject updatedFile, int expectedVersion) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(FileStorageMapper.class).completeFileCas(
          updatedFile.id(),
          updatedFile.tenantId(),
          updatedFile.virusScanStatus().name(),
          updatedFile.status().name(),
          expectedVersion,
          FilePersistenceConverter.toUtc(updatedFile.updatedAt())) == 1;
    }
  }
}
