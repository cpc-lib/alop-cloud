package com.company.alop.invoice.api.dto;

/** Masked recipient projection for email delivery instruction views. */
public record DeliveryRecipientDto(
    String recipientType,
    String maskedEmail,
    String displayName) {}
