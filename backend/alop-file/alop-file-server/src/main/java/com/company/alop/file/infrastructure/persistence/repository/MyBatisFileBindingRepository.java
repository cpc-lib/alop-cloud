package com.company.alop.file.infrastructure.persistence.repository;

import com.company.alop.file.domain.binding.FileBinding;
import com.company.alop.file.domain.repository.FileBindingRepository;
import com.company.alop.file.infrastructure.persistence.converter.FilePersistenceConverter;
import com.company.alop.file.infrastructure.persistence.mapper.FileStorageMapper;
import java.util.List;
import java.util.Objects;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus XML backed repository implementation for {@link FileBinding}. */
public class MyBatisFileBindingRepository implements FileBindingRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisFileBindingRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public void insert(FileBinding binding) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(FileStorageMapper.class).insertBinding(
          binding.id(), binding.tenantId(), binding.fileId(),
          binding.businessType(), binding.businessId(), binding.tag(),
          binding.boundBy(), FilePersistenceConverter.toUtc(binding.createdAt()));
    }
  }

  @Override
  public List<FileBinding> findByBusiness(long tenantId, String businessType, long businessId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(FileStorageMapper.class)
          .listBindings(tenantId, businessType, businessId)
          .stream()
          .map(FilePersistenceConverter::toFileBindingEntity)
          .map(FilePersistenceConverter::toDomain)
          .toList();
    }
  }
}
