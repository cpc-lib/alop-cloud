package com.company.alop.agreement.domain.model;

import java.util.ArrayList;
import java.util.List;

/**
 * ADR-010 closure gate facts: CLOSED requires handover, occupancy, receivable, deposit,
 * refund, invoice, reconciliation and Saga conditions to be completed.
 */
public record AgreementClosureFacts(
    boolean handoverCompleted,
    boolean occupancyEnded,
    boolean receivableSettled,
    boolean depositSettled,
    boolean refundCompleted,
    boolean invoiceCompleted,
    boolean reconciliationCompleted,
    boolean sagaCompleted) {

  public static AgreementClosureFacts allCompleted() {
    return new AgreementClosureFacts(true, true, true, true, true, true, true, true);
  }

  public List<String> blockers() {
    List<String> blockers = new ArrayList<>();
    if (!handoverCompleted) blockers.add("HANDOVER");
    if (!occupancyEnded) blockers.add("OCCUPANCY");
    if (!receivableSettled) blockers.add("RECEIVABLE");
    if (!depositSettled) blockers.add("DEPOSIT");
    if (!refundCompleted) blockers.add("REFUND");
    if (!invoiceCompleted) blockers.add("INVOICE");
    if (!reconciliationCompleted) blockers.add("RECONCILIATION");
    if (!sagaCompleted) blockers.add("SAGA");
    return List.copyOf(blockers);
  }

  public boolean closable() {
    return blockers().isEmpty();
  }
}
