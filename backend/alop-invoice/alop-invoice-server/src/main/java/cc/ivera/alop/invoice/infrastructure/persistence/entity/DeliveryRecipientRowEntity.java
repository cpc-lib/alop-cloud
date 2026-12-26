package cc.ivera.alop.invoice.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code invoice_delivery_recipient} rows. */
public class DeliveryRecipientRowEntity {
  private String recipientType;
  private String emailCiphertext;
  private String displayName;

  public String getRecipientType() { return recipientType; }
  public void setRecipientType(String recipientType) { this.recipientType = recipientType; }
  public String getEmailCiphertext() { return emailCiphertext; }
  public void setEmailCiphertext(String emailCiphertext) { this.emailCiphertext = emailCiphertext; }
  public String getDisplayName() { return displayName; }
  public void setDisplayName(String displayName) { this.displayName = displayName; }
}
