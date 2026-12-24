package com.company.alop.notification.api.enums;

/**
 * Recipient resolution strategies supported by notification rules (DOMAIN-SPEC section 10).
 */
public enum RecipientStrategy {
  CUSTOMER_PRIMARY_CONTACT,
  CUSTOMER_ALL_BILLING_CONTACTS,
  AGREEMENT_CONTACT,
  ASSET_MANAGER,
  OPPORTUNITY_OWNER,
  FINANCE_OWNER,
  WORK_ORDER_ASSIGNEE,
  EXPLICIT_RECIPIENT
}
