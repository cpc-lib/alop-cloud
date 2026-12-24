package com.company.alop.file.domain.repository;

import com.company.alop.file.domain.fileobject.FileObject;
import java.util.Optional;

/** Pure domain repository port for {@link FileObject} aggregates. */
public interface FileObjectRepository {

  Optional<FileObject> findByTenantAndId(long tenantId, long fileId);

  void insert(FileObject fileObject);

  boolean completeScanCas(FileObject updatedFile, int expectedVersion);
}
