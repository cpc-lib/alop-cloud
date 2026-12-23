package com.company.alop.agreement.domain.party;

import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import java.time.Instant;
import java.util.Objects;

/** Effective-dated agreement party with masked legal identity snapshots. */
public class AgreementParty {

  public static final String STATUS_ACTIVE = "ACTIVE";
  public static final String STATUS_REMOVED = "REMOVED";

  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final PartyRole partyRole;
  private final PartyType partyType;
  private final Long customerId;
  private final Long organizationId;
  private final String externalPartyRef;
  private final String legalNameSnapshot;
  private final String unifiedCreditCodeSnapshot;
  private final String idNumberMaskedSnapshot;
  private final String contactNameSnapshot;
  private final String phoneMaskedSnapshot;
  private final String emailMaskedSnapshot;
  private final String addressSnapshot;
  private final String bankNameSnapshot;
  private final String bankAccountMaskedSnapshot;
  private final String taxNoSnapshot;
  private final Instant effectiveFrom;
  private Instant effectiveTo;
  private String status;
  private final String sourceType;
  private final Long sourceId;
  private int version;

  private AgreementParty(
      long id, long tenantId, long agreementId, PartyRole partyRole, PartyType partyType,
      Long customerId, Long organizationId, String externalPartyRef, String legalNameSnapshot,
      String unifiedCreditCodeSnapshot, String idNumberMaskedSnapshot, String contactNameSnapshot,
      String phoneMaskedSnapshot, String emailMaskedSnapshot, String addressSnapshot,
      String bankNameSnapshot, String bankAccountMaskedSnapshot, String taxNoSnapshot,
      Instant effectiveFrom, Instant effectiveTo, String status, String sourceType, Long sourceId,
      int version) {
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.partyRole = partyRole;
    this.partyType = partyType;
    this.customerId = customerId;
    this.organizationId = organizationId;
    this.externalPartyRef = externalPartyRef;
    this.legalNameSnapshot = legalNameSnapshot;
    this.unifiedCreditCodeSnapshot = unifiedCreditCodeSnapshot;
    this.idNumberMaskedSnapshot = idNumberMaskedSnapshot;
    this.contactNameSnapshot = contactNameSnapshot;
    this.phoneMaskedSnapshot = phoneMaskedSnapshot;
    this.emailMaskedSnapshot = emailMaskedSnapshot;
    this.addressSnapshot = addressSnapshot;
    this.bankNameSnapshot = bankNameSnapshot;
    this.bankAccountMaskedSnapshot = bankAccountMaskedSnapshot;
    this.taxNoSnapshot = taxNoSnapshot;
    this.effectiveFrom = effectiveFrom;
    this.effectiveTo = effectiveTo;
    this.status = status;
    this.sourceType = sourceType;
    this.sourceId = sourceId;
    this.version = version;
  }

  public static AgreementParty create(
      long id, long tenantId, long agreementId, PartyRole partyRole, PartyType partyType,
      Long customerId, Long organizationId, String externalPartyRef, String legalNameSnapshot,
      String unifiedCreditCodeSnapshot, String idNumberMaskedSnapshot, String contactNameSnapshot,
      String phoneMaskedSnapshot, String emailMaskedSnapshot, String addressSnapshot,
      String bankNameSnapshot, String bankAccountMaskedSnapshot, String taxNoSnapshot,
      Instant effectiveFrom, Instant effectiveTo, String sourceType, Long sourceId) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0) {
      throw new IllegalArgumentException("Agreement party identifiers must be positive");
    }
    Objects.requireNonNull(partyRole, "partyRole must not be null");
    Objects.requireNonNull(partyType, "partyType must not be null");
    if (legalNameSnapshot == null || legalNameSnapshot.isBlank()) {
      throw new IllegalArgumentException("legalNameSnapshot must not be blank");
    }
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    if (effectiveTo != null && !effectiveFrom.isBefore(effectiveTo)) {
      throw new IllegalArgumentException("effectiveTo must be after effectiveFrom");
    }
    if (customerId == null && organizationId == null
        && (externalPartyRef == null || externalPartyRef.isBlank())) {
      throw new IllegalArgumentException("Party must reference a customer, organization or external party");
    }
    return new AgreementParty(
        id, tenantId, agreementId, partyRole, partyType, customerId, organizationId,
        externalPartyRef, legalNameSnapshot.trim(), unifiedCreditCodeSnapshot,
        idNumberMaskedSnapshot, contactNameSnapshot, phoneMaskedSnapshot, emailMaskedSnapshot,
        addressSnapshot, bankNameSnapshot, bankAccountMaskedSnapshot, taxNoSnapshot,
        effectiveFrom, effectiveTo, STATUS_ACTIVE, sourceType == null ? "MANUAL" : sourceType,
        sourceId, 0);
  }

  public static AgreementParty rehydrate(
      long id, long tenantId, long agreementId, PartyRole partyRole, PartyType partyType,
      Long customerId, Long organizationId, String externalPartyRef, String legalNameSnapshot,
      String unifiedCreditCodeSnapshot, String idNumberMaskedSnapshot, String contactNameSnapshot,
      String phoneMaskedSnapshot, String emailMaskedSnapshot, String addressSnapshot,
      String bankNameSnapshot, String bankAccountMaskedSnapshot, String taxNoSnapshot,
      Instant effectiveFrom, Instant effectiveTo, String status, String sourceType, Long sourceId,
      int version) {
    return new AgreementParty(
        id, tenantId, agreementId, partyRole, partyType, customerId, organizationId,
        externalPartyRef, legalNameSnapshot, unifiedCreditCodeSnapshot, idNumberMaskedSnapshot,
        contactNameSnapshot, phoneMaskedSnapshot, emailMaskedSnapshot, addressSnapshot,
        bankNameSnapshot, bankAccountMaskedSnapshot, taxNoSnapshot, effectiveFrom, effectiveTo,
        status, sourceType, sourceId, version);
  }

  /** Draft-only removal; history is retained via status/effectiveTo, never deleted. */
  public void remove(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (!STATUS_ACTIVE.equals(status)) {
      throw new IllegalStateException("Only ACTIVE party can be removed");
    }
    this.status = STATUS_REMOVED;
    this.effectiveTo = now;
    this.version++;
  }

  public boolean activeAt(Instant instant) {
    return STATUS_ACTIVE.equals(status) && instant != null && !instant.isBefore(effectiveFrom)
        && (effectiveTo == null || instant.isBefore(effectiveTo));
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public PartyRole partyRole() { return partyRole; }
  public PartyType partyType() { return partyType; }
  public Long customerId() { return customerId; }
  public Long organizationId() { return organizationId; }
  public String externalPartyRef() { return externalPartyRef; }
  public String legalNameSnapshot() { return legalNameSnapshot; }
  public String unifiedCreditCodeSnapshot() { return unifiedCreditCodeSnapshot; }
  public String idNumberMaskedSnapshot() { return idNumberMaskedSnapshot; }
  public String contactNameSnapshot() { return contactNameSnapshot; }
  public String phoneMaskedSnapshot() { return phoneMaskedSnapshot; }
  public String emailMaskedSnapshot() { return emailMaskedSnapshot; }
  public String addressSnapshot() { return addressSnapshot; }
  public String bankNameSnapshot() { return bankNameSnapshot; }
  public String bankAccountMaskedSnapshot() { return bankAccountMaskedSnapshot; }
  public String taxNoSnapshot() { return taxNoSnapshot; }
  public Instant effectiveFrom() { return effectiveFrom; }
  public Instant effectiveTo() { return effectiveTo; }
  public String status() { return status; }
  public String sourceType() { return sourceType; }
  public Long sourceId() { return sourceId; }
  public int version() { return version; }
}
