package com.company.alop.file.api.dto;

/** External transfer object describing a link between a file object and a business entity. */
public record FileBindingDto(
    long id,
    long tenantId,
    long fileId,
    String businessType,
    long businessId,
    String tag,
    long boundBy) {}
