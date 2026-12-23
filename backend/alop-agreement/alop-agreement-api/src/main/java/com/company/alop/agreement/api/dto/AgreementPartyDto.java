package com.company.alop.agreement.api.dto;

import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import java.time.Instant;

/** Effective-dated agreement party view with masked legal identity snapshots. */
public record AgreementPartyDto(
    long id,
    long tenantId,
    long agreementId,
    PartyRole partyRole,
    PartyType partyType,
    Long customerId,
    Long organizationId,
    String externalPartyRef,
    String legalNameSnapshot,
    String unifiedCreditCodeSnapshot,
    String idNumberMaskedSnapshot,
    String contactNameSnapshot,
    String phoneMaskedSnapshot,
    String emailMaskedSnapshot,
    String addressSnapshot,
    String bankNameSnapshot,
    String bankAccountMaskedSnapshot,
    String taxNoSnapshot,
    Instant effectiveFrom,
    Instant effectiveTo,
    String status,
    String sourceType,
    Long sourceId,
    int version) {}
