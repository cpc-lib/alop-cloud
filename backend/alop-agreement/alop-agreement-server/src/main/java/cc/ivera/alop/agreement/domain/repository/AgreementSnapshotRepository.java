package cc.ivera.alop.agreement.domain.repository;

import cc.ivera.alop.agreement.domain.snapshot.AgreementSnapshot;
import java.util.List;
import java.util.Optional;

public interface AgreementSnapshotRepository {

  void create(AgreementSnapshot snapshot);

  List<AgreementSnapshot> listByAgreement(long tenantId, long agreementId);

  Optional<AgreementSnapshot> findLatest(long tenantId, long agreementId, String snapshotType);
}
