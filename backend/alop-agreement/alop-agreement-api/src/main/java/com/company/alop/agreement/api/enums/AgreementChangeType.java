package com.company.alop.agreement.api.enums;

/** Agreement change categories. Signed/effective changes append a new effective record. */
public enum AgreementChangeType {
  PARTY_CHANGE,
  RESOURCE_CHANGE,
  PRICE_CHANGE,
  TERM_CHANGE,
  RENEWAL,
  OTHER
}
