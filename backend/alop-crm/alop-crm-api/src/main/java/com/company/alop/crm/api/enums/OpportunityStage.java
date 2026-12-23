package com.company.alop.crm.api.enums;

/** Opportunity pipeline stages from crm STATE-MACHINE.md. */
public enum OpportunityStage {
  NEW,
  QUALIFIED,
  MATCHING,
  VIEWING,
  QUOTATION,
  NEGOTIATION,
  RESERVATION,
  CONTRACTING,
  WON,
  LOST
}
