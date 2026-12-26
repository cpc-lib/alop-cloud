package cc.ivera.alop.agreement.api.client;

import cc.ivera.alop.agreement.api.dto.AgreementClosureReadinessDto;

/** Internal contract used by orchestration to evaluate agreement closure gates. */
public interface AgreementClosureClient {

  AgreementClosureReadinessDto closureReadiness(long tenantId, long agreementId);
}
