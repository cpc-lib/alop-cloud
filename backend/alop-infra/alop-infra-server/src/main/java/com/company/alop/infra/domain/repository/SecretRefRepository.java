package com.company.alop.infra.domain.repository;

import com.company.alop.infra.domain.secretref.SecretRef;
import java.util.List;
import java.util.Optional;

/** Domain repository port for opaque {@link SecretRef} entries. */
public interface SecretRefRepository {

    SecretRef save(SecretRef ref, Integer expectedVersion);

    Optional<SecretRef> findByKey(long tenantId, String secretKey);

    List<SecretRef> listByTenant(long tenantId);
}
