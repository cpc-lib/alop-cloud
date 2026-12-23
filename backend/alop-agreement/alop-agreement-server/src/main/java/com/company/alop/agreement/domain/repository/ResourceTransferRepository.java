package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import java.util.List;
import java.util.Optional;

public interface ResourceTransferRepository {

  void create(ResourceTransfer transfer);

  Optional<ResourceTransfer> findById(long tenantId, long transferId);

  List<ResourceTransfer> listByAgreement(long tenantId, long agreementId);

  boolean save(ResourceTransfer transfer, int expectedVersion);
}
