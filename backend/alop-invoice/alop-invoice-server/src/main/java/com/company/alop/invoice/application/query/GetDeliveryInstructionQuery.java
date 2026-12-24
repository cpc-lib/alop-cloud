package com.company.alop.invoice.application.query;

/** Query to fetch an invoice delivery instruction detail for internal notification rendering. */
public record GetDeliveryInstructionQuery(long tenantId, long instructionId) {}
