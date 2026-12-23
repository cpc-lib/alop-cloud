package com.company.alop.agreement.application.command;

import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import java.time.Instant;

/** AGREEMENT-PARTY-SPEC commands for draft edits and signed PARTY_CHANGE flows. */
public final class AgreementPartyCommands {

  private AgreementPartyCommands() {}

  public record AddAgreementPartyCommand(
      long tenantId, long agreementId, long operatorId, PartyRole partyRole, PartyType partyType,
      Long customerId, Long organizationId, String externalPartyRef, String legalNameSnapshot,
      String unifiedCreditCodeSnapshot, String idNumberRaw, String contactNameSnapshot,
      String phoneRaw, String emailRaw, String addressSnapshot, String bankNameSnapshot,
      String bankAccountRaw, String taxNoSnapshot, Instant effectiveFrom, Instant effectiveTo,
      Instant now) {}

  public record RemoveAgreementPartyCommand(
      long tenantId, long agreementId, long partyId, int expectedVersion, long operatorId,
      Instant now) {}

  public record ChangeAgreementPartyCommand(
      long tenantId, long agreementId, long changeId, String changeNo, long operatorId,
      PartyRole partyRole, PartyType partyType, Long customerId, Long organizationId,
      String externalPartyRef, String legalNameSnapshot, String unifiedCreditCodeSnapshot,
      String idNumberRaw, String contactNameSnapshot, String phoneRaw, String emailRaw,
      String addressSnapshot, String bankNameSnapshot, String bankAccountRaw,
      String taxNoSnapshot, Instant effectiveDate, String reason, Instant now) {}
}
