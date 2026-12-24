package com.company.alop.file.domain.repository;

import com.company.alop.file.domain.binding.FileBinding;
import java.util.List;

/** Pure domain repository port for {@link FileBinding} links. */
public interface FileBindingRepository {

  void insert(FileBinding binding);

  List<FileBinding> findByBusiness(long tenantId, String businessType, long businessId);
}
