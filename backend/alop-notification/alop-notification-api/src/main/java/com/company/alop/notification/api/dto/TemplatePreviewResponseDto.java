package com.company.alop.notification.api.dto;

/**
 * Rendered preview result returned by template preview API.
 */
public record TemplatePreviewResponseDto(
    String templateCode,
    String channel,
    int versionNo,
    String renderedSubject,
    String renderedBody,
    String contentHash) {}
