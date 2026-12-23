package com.company.alop.agreement.api.dto;

import java.util.List;

/** Internal closure-gate readiness projection consumed by tenant termination / orchestration. */
public record AgreementClosureReadinessDto(
    long agreementId,
    boolean closable,
    List<String> blockers) {}
