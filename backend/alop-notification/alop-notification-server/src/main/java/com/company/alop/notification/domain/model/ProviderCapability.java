package com.company.alop.notification.domain.model;

/**
 * Capability flags exposed by SMS and Email provider adapters (PROVIDER-SPEC).
 */
public record ProviderCapability(
    boolean html,
    boolean attachments,
    boolean deliveryReceipt,
    boolean bounceWebhook,
    boolean customSender,
    boolean replyTo,
    long maxAttachmentBytes,
    boolean templateMessage,
    boolean internationalNumber,
    boolean senderId,
    boolean statusQuery) {

  public static ProviderCapability smtpRelayDefault() {
    return new ProviderCapability(true, true, false, false, true, true, 10_485_760L, false, false, false, false);
  }

  public static ProviderCapability emailApiWithReceipts() {
    return new ProviderCapability(true, true, true, true, true, true, 10_485_760L, false, false, false, true);
  }

  public static ProviderCapability smsWithReceipts() {
    return new ProviderCapability(false, false, true, false, false, false, 0L, true, true, true, true);
  }
}
